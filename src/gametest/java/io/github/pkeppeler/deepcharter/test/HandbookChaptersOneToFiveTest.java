package io.github.pkeppeler.deepcharter.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterData;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapter;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.handbook.HandbookTuning;
import io.github.pkeppeler.deepcharter.handbook.HandbookVisibility;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.terminal.TerminalRefusal;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TerminalParts;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for #81: chapters 1 to 5 and their directives are pinned, their lang text is real, and a scripted run by a
 * two-player charter completes the five chapters in order, the directives fired from the real events of the game.
 */
public class HandbookChaptersOneToFiveTest {
    private static final String SAMPLE = "sample";
    private static final BlockPos TERMINAL = new BlockPos(0, 1, 0);

    /**
     * The permanent ids: a world's saved progress names these directives. The one rename since they were pinned is
     * chapter 1's {@code mine_iron_ore}, now {@code gather_scrap} (#245, ADR 0047); {@link HandbookProgressData} reads
     * the old id as the new one. Chapter 1's {@code smelt_charcoal} was added later (#1423); a store saved before it
     * counts a finished chapter 1 as having done it. Chapter 1's {@code join_charter} came first later still (#1585): a
     * charter has always done it, so a store needs no carry for it.
     */
    static final Map<String, List<String>> PINNED = Map.of(
            "deepcharter:welcome",
                    List.of(
                            "deepcharter:handbook/welcome/join_charter",
                            "deepcharter:handbook/welcome/gather_wood",
                            "deepcharter:handbook/welcome/craft_crafting_table",
                            "deepcharter:handbook/welcome/craft_stone_tools",
                            "deepcharter:handbook/welcome/gather_scrap",
                            "deepcharter:handbook/welcome/smelt_charcoal",
                            "deepcharter:handbook/welcome/smelt_iron",
                            "deepcharter:handbook/welcome/craft_scanner",
                            "deepcharter:handbook/welcome/make_light"),
            "deepcharter:back_online",
                    List.of(
                            "deepcharter:handbook/back_online/repair_fuel_pump",
                            "deepcharter:handbook/back_online/repair_ore_processor",
                            "deepcharter:handbook/back_online/repair_upgrade_terminal"),
            "deepcharter:meet_the_mole",
                    List.of(
                            "deepcharter:handbook/meet_the_mole/repair_mole",
                            "deepcharter:handbook/meet_the_mole/board_mole"),
            "deepcharter:fuel_is_life",
                    List.of(
                            "deepcharter:handbook/fuel_is_life/refuel_mole",
                            "deepcharter:handbook/fuel_is_life/fly_mole",
                            "deepcharter:handbook/fuel_is_life/drill_down",
                            "deepcharter:handbook/fuel_is_life/return_to_colony"),
            "deepcharter:every_sale_counts",
                    List.of(
                            "deepcharter:handbook/every_sale_counts/haul_ore",
                            "deepcharter:handbook/every_sale_counts/sell_ore",
                            "deepcharter:handbook/every_sale_counts/buy_component",
                            "deepcharter:handbook/every_sale_counts/install_component"));

    /** Chapter 1's pinned directives, in order. */
    static List<String> chapterOne() {
        return Objects.requireNonNull(PINNED.get("deepcharter:welcome"), "chapter 1 is pinned");
    }

    /** Chapter 1's steps that ask for an item: all but the first, founding or joining a charter (#1585). */
    static List<String> chapterOneItemSteps() {
        return chapterOne().stream()
                .filter(directive -> !directive.equals(directive("welcome", "join_charter")))
                .toList();
    }

    static final List<String> ORDER = List.of(
            "deepcharter:welcome",
            "deepcharter:back_online",
            "deepcharter:meet_the_mole",
            "deepcharter:fuel_is_life",
            "deepcharter:every_sale_counts");

    /** The chapters of this issue by id in handbook order, leaving out the sample chapter that the test mod adds in front. */
    static Map<String, HandbookChapter> shipped(MinecraftServer server) {
        Map<String, HandbookChapter> chapters = new LinkedHashMap<>();
        for (Holder.Reference<HandbookChapter> chapter : HandbookChapters.all(server)) {
            if (!chapter.key().identifier().getPath().equals(SAMPLE)) {
                chapters.put(chapter.key().identifier().toString(), chapter.value());
            }
        }
        return chapters;
    }

    static List<String> directivesOf(HandbookChapter chapter) {
        return chapter.directives().stream().map(entry -> entry.id().toString()).toList();
    }

    /** A world saved before #245 holds chapter 1's old directive; its charter counts the renamed one as done, and a save writes both. */
    @GameTest
    public void aCharterThatCompletedTheOldIronDirectiveHasCompletedTheScrapOne(GameTestHelper helper) {
        CharterId charter = new CharterId(UUID.randomUUID());
        Identifier old = id(directive("welcome", "mine_iron_ore"));
        HandbookProgressData saved = new HandbookProgressData();
        saved.complete(charter, old);
        saved.complete(charter, id(directive("welcome", "gather_wood")));
        Tag tag = HandbookProgressData.CODEC.encodeStart(NbtOps.INSTANCE, saved).getOrThrow();
        HandbookProgressData loaded =
                HandbookProgressData.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
        Set<Identifier> expected =
                Set.of(old, id(directive("welcome", "gather_wood")), id(directive("welcome", "gather_scrap")));
        if (!loaded.completed(charter).equals(expected)) {
            throw helper.assertionException(
                    "the old save should read as %s, got %s", expected, loaded.completed(charter));
        }
        helper.succeed();
    }

    /**
     * A version 1 store, saved before #1423, holds a charter that finished chapter 1 without the charcoal step: it has
     * done that step too, so the new step does not reopen the chapter. A charter that lacks any one of the chapter's
     * earlier steps has not, so the carry asks for exactly those.
     */
    @GameTest
    public void aVersionOneCharterThatFinishedChapterOneHasDoneTheCharcoalStep(GameTestHelper helper) {
        Identifier charcoal = id(directive("welcome", "smelt_charcoal"));
        List<Identifier> before = chapterOneBeforeCharcoal();
        CharterId finished = new CharterId(UUID.randomUUID());
        Map<Identifier, CharterId> lacking = new LinkedHashMap<>();
        HandbookProgressData saved = new HandbookProgressData();
        before.forEach(directive -> saved.complete(finished, directive));
        for (Identifier missing : before) {
            CharterId charter = new CharterId(UUID.randomUUID());
            lacking.put(missing, charter);
            before.stream()
                    .filter(directive -> !directive.equals(missing))
                    .forEach(directive -> saved.complete(charter, directive));
        }
        HandbookProgressData loaded = reloadAsVersionOne(saved);
        if (!loaded.completed(finished).contains(charcoal)) {
            throw helper.assertionException(
                    "a charter that finished chapter 1 should have done %s, got %s",
                    charcoal, loaded.completed(finished));
        }
        lacking.forEach((missing, charter) -> {
            if (loaded.completed(charter).contains(charcoal)) {
                throw helper.assertionException(
                        "a charter without %s is still on chapter 1 and should not have done %s", missing, charcoal);
            }
        });
        helper.succeed();
    }

    /** The carry runs once: a store of this version that lacks the charcoal step still lacks it after a reload. */
    @GameTest
    public void aCurrentCharterThatSkippedTheCharcoalStepStillLacksItAfterAReload(GameTestHelper helper) {
        Identifier charcoal = id(directive("welcome", "smelt_charcoal"));
        CharterId charter = new CharterId(UUID.randomUUID());
        HandbookProgressData saved = new HandbookProgressData();
        chapterOneBeforeCharcoal().forEach(directive -> saved.complete(charter, directive));
        Tag tag = HandbookProgressData.CODEC.encodeStart(NbtOps.INSTANCE, saved).getOrThrow();
        if (!(tag instanceof CompoundTag compound)
                || compound.getIntOr(Versioned.VERSION_KEY, -1) != HandbookProgressData.VERSION) {
            throw helper.assertionException(
                    "the store should save as version %s, got %s", HandbookProgressData.VERSION, tag);
        }
        HandbookProgressData loaded =
                HandbookProgressData.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
        if (loaded.completed(charter).contains(charcoal)) {
            throw helper.assertionException("a reload should not give %s, got %s", charcoal, loaded.completed(charter));
        }
        helper.succeed();
    }

    /**
     * A store saved before #245 holds {@code mine_iron_ore}: it reads as {@code gather_scrap}, and then as the charcoal
     * step.
     */
    @GameTest
    public void aCharterSavedBeforeTheScrapRenameGetsBothTheRenameAndTheCharcoalStep(GameTestHelper helper) {
        Identifier scrap = id(directive("welcome", "gather_scrap"));
        Identifier old = id(directive("welcome", "mine_iron_ore"));
        CharterId charter = new CharterId(UUID.randomUUID());
        HandbookProgressData saved = new HandbookProgressData();
        chapterOneBeforeCharcoal().stream()
                .map(directive -> directive.equals(scrap) ? old : directive)
                .forEach(directive -> saved.complete(charter, directive));
        Set<Identifier> completed = reloadAsVersionOne(saved).completed(charter);
        if (!completed.contains(scrap) || !completed.contains(id(directive("welcome", "smelt_charcoal")))) {
            throw helper.assertionException(
                    "a pre-#245 charter should read as having done gather_scrap and smelt_charcoal, got %s", completed);
        }
        helper.succeed();
    }

    /** Chapter 1's pinned directives as they were before the charcoal step, and so before the charter step too. */
    static List<Identifier> chapterOneBeforeCharcoal() {
        return chapterOneItemSteps().stream()
                .filter(directive -> !directive.equals(directive("welcome", "smelt_charcoal")))
                .map(HandbookChaptersOneToFiveTest::id)
                .toList();
    }

    /** {@code saved} written, its version set to 1 (the shape before #1423 is the same), and read back. */
    private static HandbookProgressData reloadAsVersionOne(HandbookProgressData saved) {
        CompoundTag tag = (CompoundTag)
                HandbookProgressData.CODEC.encodeStart(NbtOps.INSTANCE, saved).getOrThrow();
        tag.putInt(Versioned.VERSION_KEY, 1);
        return HandbookProgressData.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
    }

    /**
     * A fungal stalk smelted in a real furnace, fuelled by another stalk, completes chapter 1's charcoal step once the
     * player takes the charcoal out of the furnace (#1423).
     */
    @GameTest(maxTicks = 600)
    public void smeltingAFungalStalkIntoCharcoalCompletesItsDirective(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Identifier charcoal = id(directive("welcome", "smelt_charcoal"));
        MockPlayer burner = MockPlayers.join(helper, "Burner");
        foundCharter(helper, server, burner);
        ServerPlayer player = burner.player();
        BlockPos at = helper.absolutePos(TERMINAL);
        helper.getLevel().setBlock(at, Blocks.FURNACE.defaultBlockState(), 3);
        if (!(helper.getLevel().getBlockEntity(at) instanceof FurnaceBlockEntity furnace)) {
            throw helper.assertionException("no furnace at %s", at);
        }
        furnace.setItem(FURNACE_INPUT, new ItemStack(ours("fungal_stalk")));
        furnace.setItem(FURNACE_FUEL, new ItemStack(ours("fungal_stalk")));
        boolean[] taken = {false};
        helper.succeedWhen(() -> {
            if (!taken[0]) {
                if (!furnace.getItem(FURNACE_RESULT).is(Items.CHARCOAL)) {
                    throw helper.assertionException("waiting for the stalk to smelt");
                }
                if (completed(server, player).contains(charcoal)) {
                    throw helper.assertionException("the step completed before the charcoal was taken");
                }
                player.openMenu(furnace);
                player.containerMenu.clicked(FURNACE_RESULT, 0, ContainerInput.QUICK_MOVE, player);
                taken[0] = true;
            }
            if (!player.getInventory().contains(new ItemStack(Items.CHARCOAL))) {
                throw helper.assertionException(
                        "the charcoal should be in the player's pack; the furnace's output holds %s, the open menu is %s",
                        furnace.getItem(FURNACE_RESULT), player.containerMenu);
            }
            if (!completed(server, player).contains(charcoal)) {
                throw helper.assertionException(
                        "taking the charcoal should complete %s, got %s", charcoal, completed(server, player));
            }
        });
    }

    /** The slots of a furnace, which are also its menu's first three slots. */
    private static final int FURNACE_INPUT = 0;

    private static final int FURNACE_FUEL = 1;
    private static final int FURNACE_RESULT = 2;

    @GameTest
    public void chaptersOneToFiveAndTheirDirectivesArePinnedInOrder(GameTestHelper helper) {
        Map<String, HandbookChapter> chapters = shipped(helper.getLevel().getServer());
        // Chapters 6 to 9 follow these five (#84).
        List<String> firstFive = new ArrayList<>(chapters.keySet()).subList(0, ORDER.size());
        if (!firstFive.equals(ORDER)) {
            throw helper.assertionException(
                    "the first chapters should be %s in order, got %s", ORDER, chapters.keySet());
        }
        int order = 1;
        for (String id : ORDER) {
            HandbookChapter chapter = Objects.requireNonNull(chapters.get(id), () -> "no shipped chapter " + id);
            List<String> pinned = Objects.requireNonNull(PINNED.get(id), () -> "no pinned directives for " + id);
            if (chapter.order() != order++ || !directivesOf(chapter).equals(pinned)) {
                throw helper.assertionException(
                        "chapter %s should be number %s with directives %s, got %s with %s",
                        id, order - 1, pinned, chapter.order(), directivesOf(chapter));
            }
        }
        helper.succeed();
    }

    /** The triggers of a directive's advancement that complete it on obtaining or crafting an item (#1260). */
    private static final Set<String> ITEM_TRIGGERS =
            Set.of("minecraft:inventory_changed", "minecraft:recipe_crafted", "minecraft:crafter_recipe_crafted");

    /**
     * Every directive whose advancement completes on an obtained or crafted item names what the step asks for in
     * {@code targets} (not its ingredients), so its index card shows it and a click opens the shown item's recipe
     * (#1260). Every item or {@code any_of} choice is real and accepted by the advancement, and every item or tag the
     * advancement accepts is covered by some slot, so the card neither shows what the step does not ask for nor leaves
     * out what finishes it. A new directive of that kind that names no item fails here. Directives that a
     * {@code deepcharter:directive} trigger completes name no item, so they are out of scope.
     */
    @GameTest
    public void everyItemDirectiveNamesTheRealItemsItAsksFor(GameTestHelper helper) {
        int itemDirectives = 0;
        for (HandbookChapter chapter : shipped(helper.getLevel().getServer()).values()) {
            for (HandbookChapter.Entry entry : chapter.directives()) {
                List<String> accepted = acceptedItems(entry.id());
                if (accepted.isEmpty()) {
                    continue;
                }
                itemDirectives++;
                if (entry.targets().isEmpty()) {
                    throw helper.assertionException(
                            "directive %s is completed by an item but names no target item", entry.id());
                }
                Set<String> covered = new HashSet<>();
                for (HandbookChapter.TargetSlot slot : entry.targets()) {
                    List<HandbookChapter.Choice> choices = switch (slot) {
                        case HandbookChapter.Target target -> List.of(new HandbookChapter.Choice(target.item(), false));
                        case HandbookChapter.AnyOf any -> any.choices();
                    };
                    for (HandbookChapter.Choice choice : choices) {
                        String written = (choice.tag() ? "#" : "") + choice.id();
                        if (choice.items().isEmpty()) {
                            throw helper.assertionException(
                                    "directive %s names %s, which is no registered item or a tag with none",
                                    entry.id(), written);
                        }
                        if (choice.tag()
                                ? !accepted.contains(written)
                                : accepted.stream()
                                        .noneMatch(predicate -> accepts(
                                                predicate, choice.items().getFirst()))) {
                            throw helper.assertionException(
                                    "directive %s names %s, which its advancement does not ask for (%s)",
                                    entry.id(), written, accepted);
                        }
                        covered.add(written);
                    }
                }
                for (String predicate : accepted) {
                    if (!covered.contains(predicate)) {
                        throw helper.assertionException(
                                "directive %s is finished by %s, but no target covers it (%s)",
                                entry.id(), predicate, covered);
                    }
                }
            }
        }
        if (itemDirectives < chapterOneItemSteps().size()) {
            throw helper.assertionException(
                    "the shipped chapters should hold at least the %s item directives of chapter 1, found %s",
                    chapterOneItemSteps().size(), itemDirectives);
        }
        helper.succeed();
    }

    /**
     * How many directives the shipped chapter {@code chapter} (its id's path) has, read from its data file, for a test
     * that has no server to ask.
     */
    static int shippedSteps(String chapter) {
        String path =
                "/data/" + DeepCharter.MOD_ID + "/" + DeepCharter.MOD_ID + "/handbook_chapter/" + chapter + ".json";
        try (InputStream stream = HandbookChaptersOneToFiveTest.class.getResourceAsStream(path)) {
            return JsonParser.parseReader(new InputStreamReader(
                            Objects.requireNonNull(stream, () -> "no chapter " + path), StandardCharsets.UTF_8))
                    .getAsJsonObject()
                    .getAsJsonArray("directives")
                    .size();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Whether an advancement's item predicate, an item id or a {@code #tag}, takes {@code item}. */
    private static boolean accepts(String predicate, Item item) {
        return predicate.startsWith("#")
                ? new ItemStack(item).is(TagKey.create(Registries.ITEM, Identifier.parse(predicate.substring(1))))
                : BuiltInRegistries.ITEM.getKey(item).equals(Identifier.parse(predicate));
    }

    /**
     * The item predicates of the item triggers of the advancement a directive shares its id with; empty when it has
     * none.
     */
    private static List<String> acceptedItems(Identifier directive) {
        String path = "/data/" + directive.getNamespace() + "/advancement/" + directive.getPath() + ".json";
        List<String> accepted = new ArrayList<>();
        try (InputStream stream = HandbookChaptersOneToFiveTest.class.getResourceAsStream(path)) {
            JsonObject json = JsonParser.parseReader(new InputStreamReader(
                            Objects.requireNonNull(stream, () -> "no advancement " + path), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            for (var criterion : json.getAsJsonObject("criteria").asMap().values()) {
                JsonObject trigger = criterion.getAsJsonObject();
                if (!ITEM_TRIGGERS.contains(trigger.get("trigger").getAsString())) {
                    continue;
                }
                var conditions = trigger.getAsJsonObject("conditions");
                if (conditions == null || !conditions.has("items")) {
                    throw new IllegalStateException(path + " has an item trigger with no items to match");
                }
                for (var predicate : conditions.getAsJsonArray("items")) {
                    var items = predicate.getAsJsonObject().get("items");
                    if (items.isJsonArray()) {
                        items.getAsJsonArray().forEach(item -> accepted.add(item.getAsString()));
                    } else {
                        accepted.add(items.getAsString());
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return accepted;
    }

    /** A target is one item or an {@code any_of} of items and tags with one count; any other shape is refused. */
    @GameTest
    public void aTargetIsOneItemOrAnyOfSeveralAndNothingElse(GameTestHelper helper) {
        JsonObject any = JsonParser.parseString(
                        "{\"any_of\": [\"minecraft:torch\", \"#minecraft:logs\"], \"count\": 2}")
                .getAsJsonObject();
        HandbookChapter.TargetSlot slot = HandbookChapter.TargetSlot.CODEC
                .parse(com.mojang.serialization.JsonOps.INSTANCE, any)
                .getOrThrow();
        if (!(slot instanceof HandbookChapter.AnyOf anyOf)
                || anyOf.count() != 2
                || anyOf.choices().size() != 2
                || !anyOf.choices().get(1).tag()
                || !anyOf.items().contains(Items.TORCH)
                || !anyOf.items().contains(Items.OAK_LOG)) {
            throw helper.assertionException("any_of should read as a torch or any log with count 2, got %s", slot);
        }
        for (String bad : List.of(
                "{\"item\": \"minecraft:torch\", \"any_of\": [\"minecraft:stick\"], \"count\": 1}",
                "{\"count\": 1}",
                "{\"any_of\": [], \"count\": 1}")) {
            if (HandbookChapter.TargetSlot.CODEC
                    .parse(com.mojang.serialization.JsonOps.INSTANCE, JsonParser.parseString(bad))
                    .result()
                    .isPresent()) {
                throw helper.assertionException("the target %s should be refused", bad);
            }
        }
        helper.succeed();
    }

    /**
     * A directive without {@code targets} targets nothing, and a target of count 0 is refused when the chapter loads.
     */
    @GameTest
    public void targetsAreOptionalAndACountOfZeroIsRefused(GameTestHelper helper) {
        JsonObject bare = JsonParser.parseString("{\"id\": \"deepcharter:x\", \"text\": \"x\"}")
                .getAsJsonObject();
        HandbookChapter.Entry entry = HandbookChapter.Entry.CODEC
                .parse(com.mojang.serialization.JsonOps.INSTANCE, bare)
                .getOrThrow();
        if (!entry.targets().isEmpty()) {
            throw helper.assertionException("an entry without targets should target nothing, got %s", entry.targets());
        }
        JsonObject zero = JsonParser.parseString(
                        "{\"id\": \"deepcharter:x\", \"text\": \"x\", \"targets\": [{\"item\": \"minecraft:stick\", \"count\": 0}]}")
                .getAsJsonObject();
        if (HandbookChapter.Entry.CODEC
                .parse(com.mojang.serialization.JsonOps.INSTANCE, zero)
                .result()
                .isPresent()) {
            throw helper.assertionException("a target of count 0 should be refused");
        }
        helper.succeed();
    }

    static final Pattern PROSE_KEY =
            Pattern.compile("deepcharter\\.handbook\\.(chapter\\..*\\.(text\\.\\d+(\\.margin)?|margin)|appendix\\..*)");

    /**
     * Every title, directive line, text page, margin note and appendix line is a real line of the language file, none a placeholder.
     * The text keys are found by counting up from 1, and every prose key the file holds is checked, so a page added later is covered.
     */
    @GameTest
    public void everyChapterTextIsInTheLanguageFileAndIsNotAPlaceholder(GameTestHelper helper) {
        JsonObject lang = lang();
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, HandbookChapter> chapter :
                shipped(helper.getLevel().getServer()).entrySet()) {
            String base = "deepcharter.handbook.chapter.deepcharter."
                    + chapter.getKey().substring(DeepCharter.MOD_ID.length() + 1);
            keys.add(base + ".title");
            keys.add(base + ".margin");
            chapter.getValue()
                    .directives()
                    .forEach(entry -> keys.add("deepcharter.handbook.directive."
                            + entry.id()
                                    .getPath()
                                    .substring("handbook/".length())
                                    .replace('/', '.')));
            keys.addAll(pagesFrom(lang, base + ".text."));
        }
        keys.addAll(pagesFrom(lang, "deepcharter.handbook.appendix.page."));
        keys.addAll(List.of(
                "deepcharter.handbook.cover.company",
                "deepcharter.handbook.cover.subtitle",
                "deepcharter.handbook.slip.note",
                "deepcharter.handbook.slip.margin",
                "deepcharter.handbook.letter.body.1",
                "deepcharter.handbook.letter.body.2",
                "deepcharter.handbook.letter.margin",
                "deepcharter.handbook.appendix.margin"));
        lang.keySet().stream().filter(key -> PROSE_KEY.matcher(key).matches()).forEach(keys::add);
        for (String page : List.of(
                "deepcharter.handbook.chapter.deepcharter.back_online.text.2",
                "deepcharter.handbook.appendix.page.3")) {
            if (!keys.contains(page)) {
                throw helper.assertionException("the pages should include %s", page);
            }
        }
        for (String key : keys) {
            if (!lang.has(key)) {
                throw helper.assertionException("the language file should have %s", key);
            }
            if (lang.get(key).getAsString().isBlank()
                    || lang.get(key).getAsString().contains("PLACEHOLDER")) {
                throw helper.assertionException("%s should be real text, not a placeholder", key);
            }
        }
        helper.succeed();
    }

    /** {@code prefix + 1}, {@code prefix + 2}, ... while the language file has them, each with its margin note key when it has one. */
    static List<String> pagesFrom(JsonObject lang, String prefix) {
        List<String> keys = new ArrayList<>();
        for (int page = 1; lang.has(prefix + page); page++) {
            keys.add(prefix + page);
            if (lang.has(prefix + page + ".margin")) {
                keys.add(prefix + page + ".margin");
            }
        }
        return keys;
    }

    static JsonObject lang() {
        try (InputStream stream =
                HandbookChaptersOneToFiveTest.class.getResourceAsStream("/assets/deepcharter/lang/en_us.json")) {
            if (stream == null) {
                throw new IllegalStateException("no generated language file");
            }
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Identifier id(String id) {
        return Identifier.parse(id);
    }

    /** One of the mod's own items, by id: the salvage of the bootstrap (#245) is registered by the surface feature. */
    public static Item ours(String path) {
        return BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
    }

    static void give(ServerPlayer player, Item item) {
        ItemStack stack = new ItemStack(item);
        player.getInventory().add(stack.copy());
        CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), stack);
        HandbookProgress.sweep(player);
    }

    static void expectCompleted(
            GameTestHelper helper, MinecraftServer server, String step, List<ServerPlayer> crew, Set<String> expected) {
        for (ServerPlayer member : crew) {
            Set<String> actual = new LinkedHashSet<>();
            HandbookProgress.completedFor(server, member.getUUID()).stream()
                    .filter(id -> !id.getPath().startsWith("handbook/sample"))
                    .forEach(id -> actual.add(id.toString()));
            if (!actual.equals(expected)) {
                throw helper.assertionException(
                        "after %s, %s should have completed %s, got %s",
                        step, member.getGameProfile().name(), expected, actual);
            }
        }
    }

    /** The chapter the crew is on, the first with a directive left: every chapter before it shows in full and the one after it only as a preview. */
    static void expectRoadAt(GameTestHelper helper, MinecraftServer server, ServerPlayer player, int current) {
        Set<Identifier> done = HandbookProgress.completedFor(server, player.getUUID());
        List<List<Identifier>> directives = new ArrayList<>();
        shipped(server)
                .values()
                .forEach(chapter -> directives.add(chapter.directives().stream()
                        .map(HandbookChapter.Entry::id)
                        .toList()));
        List<HandbookVisibility> visibility = HandbookVisibility.of(directives, done);
        for (int index = 0; index < visibility.size(); index++) {
            HandbookVisibility expected = index <= current
                    ? HandbookVisibility.FULL
                    : index == current + 1 ? HandbookVisibility.PREVIEW : HandbookVisibility.CLASSIFIED;
            if (visibility.get(index) != expected) {
                throw helper.assertionException(
                        "with chapter %s current, chapter %s should be %s, was %s",
                        current + 1, index + 1, expected, visibility.get(index));
            }
        }
    }

    private static Set<String> through(int chapters, String... extra) {
        Set<String> directives = new LinkedHashSet<>();
        for (int index = 0; index < chapters; index++) {
            directives.addAll(PINNED.get(ORDER.get(index)));
        }
        directives.addAll(List.of(extra));
        return directives;
    }

    private static Set<String> with(Set<String> base, String... more) {
        Set<String> directives = new LinkedHashSet<>(base);
        directives.addAll(List.of(more));
        return directives;
    }

    static String directive(String chapter, String name) {
        return "deepcharter:handbook/" + chapter + "/" + name;
    }

    static void stand(GameTestHelper helper, MockPlayer mock, BlockPos terminal) {
        Vec3 centre = Vec3.atCenterOf(terminal);
        mock.teleportTo(
                helper.getLevel(),
                new Vec3(centre.x + 2, centre.y - mock.player().getEyeHeight(), centre.z),
                0,
                0);
    }

    static void expectDone(GameTestHelper helper, Optional<TerminalRefusal> refusal, String what) {
        if (refusal.isPresent()) {
            throw helper.assertionException("%s should succeed, was refused: %s", what, refusal.get());
        }
    }

    /** Puts every part of {@code type} into the terminal at {@code terminal}, one by one through the real insert action. */
    private static void repair(GameTestHelper helper, ServerPlayer player, BlockPos terminal, TerminalType type) {
        helper.getLevel().setBlock(terminal, type.block().defaultBlockState(), 3);
        for (Item part : type.parts()) {
            player.getInventory().add(new ItemStack(part));
            expectDone(helper, TerminalParts.insert(player, terminal, part), "putting " + part + " into " + type.id());
        }
    }

    /**
     * Fires REPAIRED for {@code type} with a fresh hangar record for the call and the world's back after. The hangar listens for its
     * own console, and with the world's record it would give the world's derelict Mole to this charter.
     */
    private static void fireRepaired(MinecraftServer server, TerminalType type, Charter charter, ServerPlayer player) {
        WorldData.with(
                server,
                HangarData.TYPE,
                new HangarData(),
                () -> TerminalEvents.REPAIRED.invoker().onRepaired(server, type, charter, player));
    }

    static String uniqueName() {
        return "Chapters " + UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * The scripted run: two players on one charter do what each chapter asks, through the real terminals, pod events and
     * vanilla triggers, and the chapters complete one after the other, for both of them at each step.
     */
    @GameTest(maxTicks = 200)
    public void aTwoPlayerCharterCompletesChaptersOneToFiveInOrder(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        WorldData.swap(server)
                .with(RepairState.TYPE, new RepairState())
                .with(HangarData.TYPE, new HangarData())
                .run(() -> {
                    PodEntity pod = null;
                    MockPlayer director = MockPlayers.join(helper, "Director");
                    MockPlayer crew = MockPlayers.join(helper, "Crew");
                    try {
                        ServerPlayer first = director.player();
                        ServerPlayer second = crew.player();
                        first.setGameMode(GameType.SURVIVAL);
                        second.setGameMode(GameType.SURVIVAL);
                        if (Charters.found(server, first.getUUID(), uniqueName())
                                .isPresent()) {
                            throw helper.assertionException("founding should succeed");
                        }
                        CharterId charter = Charters.charterOfOrThrow(server, first.getUUID())
                                .orElseThrow()
                                .id();
                        if (Charters.apply(server, second.getUUID(), charter).isPresent()
                                || Charters.approve(server, first.getUUID(), second.getUUID())
                                        .isPresent()
                                || Charters.deposit(server, charter, 10_000).isPresent()) {
                            throw helper.assertionException(
                                    "the second player should join the charter, which is then funded");
                        }
                        List<ServerPlayer> both = List.of(first, second);
                        BlockPos terminal = helper.absolutePos(TERMINAL);
                        stand(helper, director, terminal);
                        stand(helper, crew, terminal);
                        expectCompleted(helper, server, "joining", both, Set.of(directive("welcome", "join_charter")));
                        expectRoadAt(helper, server, first, 0);

                        // Chapter 1: bootstrap crafting, shared between the two.
                        give(first, ours("fungal_stalk"));
                        expectCompleted(
                                helper,
                                server,
                                "cutting a stalk",
                                both,
                                Set.of(directive("welcome", "join_charter"), directive("welcome", "gather_wood")));
                        give(second, Items.CRAFTING_TABLE);
                        give(second, Items.STONE_AXE);
                        give(first, ours("scrap_iron"));
                        expectCompleted(
                                helper,
                                server,
                                "gathering scrap",
                                both,
                                Set.of(
                                        directive("welcome", "join_charter"),
                                        directive("welcome", "gather_wood"),
                                        directive("welcome", "craft_crafting_table"),
                                        directive("welcome", "craft_stone_tools"),
                                        directive("welcome", "gather_scrap")));
                        expectRoadAt(helper, server, second, 0);
                        give(first, Items.CHARCOAL);
                        expectCompleted(
                                helper,
                                server,
                                "smelting a stalk",
                                both,
                                Set.of(
                                        directive("welcome", "join_charter"),
                                        directive("welcome", "gather_wood"),
                                        directive("welcome", "craft_crafting_table"),
                                        directive("welcome", "craft_stone_tools"),
                                        directive("welcome", "gather_scrap"),
                                        directive("welcome", "smelt_charcoal")));
                        give(second, Items.IRON_INGOT);
                        expectCompleted(
                                helper,
                                server,
                                "smelting scrap",
                                both,
                                Set.of(
                                        directive("welcome", "join_charter"),
                                        directive("welcome", "gather_wood"),
                                        directive("welcome", "craft_crafting_table"),
                                        directive("welcome", "craft_stone_tools"),
                                        directive("welcome", "gather_scrap"),
                                        directive("welcome", "smelt_charcoal"),
                                        directive("welcome", "smelt_iron")));
                        give(first, ours("scanner_unit"));
                        expectCompleted(
                                helper,
                                server,
                                "a scanner unit, before any light",
                                both,
                                Set.of(
                                        directive("welcome", "join_charter"),
                                        directive("welcome", "gather_wood"),
                                        directive("welcome", "craft_crafting_table"),
                                        directive("welcome", "craft_stone_tools"),
                                        directive("welcome", "gather_scrap"),
                                        directive("welcome", "smelt_charcoal"),
                                        directive("welcome", "smelt_iron"),
                                        directive("welcome", "craft_scanner")));
                        expectRoadAt(helper, server, first, 0);
                        give(second, Items.TORCH);
                        expectCompleted(helper, server, "chapter 1", both, through(1));
                        expectRoadAt(helper, server, first, 1);

                        // Chapter 2: the three terminals, in the order the world is repaired.
                        repair(helper, first, terminal, TerminalTypes.FUEL_PUMP);
                        expectCompleted(
                                helper,
                                server,
                                "the fuel pump",
                                both,
                                with(through(1), directive("back_online", "repair_fuel_pump")));
                        repair(helper, second, terminal, TerminalTypes.ORE_PROCESSOR);
                        expectCompleted(
                                helper,
                                server,
                                "the ore processor",
                                both,
                                with(
                                        through(1),
                                        directive("back_online", "repair_fuel_pump"),
                                        directive("back_online", "repair_ore_processor")));
                        expectRoadAt(helper, server, first, 1);
                        repair(helper, first, terminal, TerminalTypes.UPGRADE_TERMINAL);
                        expectCompleted(helper, server, "chapter 2", both, through(2));
                        expectRoadAt(helper, server, second, 2);

                        // Chapter 3: the Mole is repaired at the hangar console, then boarded.
                        repair(helper, second, terminal, HangarTerminal.TYPE);
                        expectCompleted(
                                helper,
                                server,
                                "the Mole",
                                both,
                                with(through(2), directive("meet_the_mole", "repair_mole")));
                        pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
                        PodComponents.register(pod, charter);
                        if (!first.startRiding(pod, true, false)) {
                            throw helper.assertionException("the player should board the pod");
                        }
                        pod.tickCount = 0;
                        PodEvents.AFTER_TICK.invoker().afterTick(pod);
                        expectCompleted(helper, server, "chapter 3", both, through(3));
                        expectRoadAt(helper, server, first, 3);

                        // Chapter 4: fuel, flight, a ten block bore, and home again. Returning counts only after
                        // the bore.
                        first.stopRiding();
                        stand(helper, director, terminal);
                        helper.getLevel()
                                .setBlock(
                                        terminal,
                                        TerminalTypes.FUEL_PUMP.block().defaultBlockState(),
                                        3);
                        pod.setPos(Vec3.atBottomCenterOf(terminal).add(2, 0, 2));
                        pod.setFuel(0f);
                        expectDone(
                                helper,
                                Terminals.act(first, terminal, FuelPump.FILL, new CompoundTag()),
                                "filling the tank");
                        expectCompleted(
                                helper,
                                server,
                                "refuelling",
                                both,
                                with(through(3), directive("fuel_is_life", "refuel_mole")));
                        first.startRiding(pod, true, false);
                        pod.setFlying(true);
                        pod.tickCount = 0;
                        PodEvents.AFTER_TICK.invoker().afterTick(pod);
                        expectCompleted(
                                helper,
                                server,
                                "flying",
                                both,
                                with(
                                        through(3),
                                        directive("fuel_is_life", "refuel_mole"),
                                        directive("fuel_is_life", "fly_mole")));
                        ColonySite.Placed colony = Colony.placed(server).orElseThrow();
                        pod.setFlying(false);
                        pod.setPos(Vec3.atBottomCenterOf(colony.center()));
                        pod.tickCount = 0;
                        PodEvents.AFTER_TICK.invoker().afterTick(pod);
                        expectCompleted(
                                helper,
                                server,
                                "being home before the bore",
                                both,
                                with(
                                        through(3),
                                        directive("fuel_is_life", "refuel_mole"),
                                        directive("fuel_is_life", "fly_mole")));
                        pod.setDrilling(true);
                        pod.setDrillDirection(Direction.DOWN);
                        pod.setPos(
                                pod.getX(),
                                colony.groundY() - HandbookTuning.DEFAULT.drillDownBlocks() + 1,
                                pod.getZ());
                        pod.tickCount = 0;
                        PodEvents.AFTER_TICK.invoker().afterTick(pod);
                        expectCompleted(
                                helper,
                                server,
                                "nine blocks down",
                                both,
                                with(
                                        through(3),
                                        directive("fuel_is_life", "refuel_mole"),
                                        directive("fuel_is_life", "fly_mole")));
                        pod.setPos(pod.getX(), colony.groundY() - HandbookTuning.DEFAULT.drillDownBlocks(), pod.getZ());
                        PodEvents.AFTER_TICK.invoker().afterTick(pod);
                        expectCompleted(
                                helper,
                                server,
                                "ten blocks down",
                                both,
                                with(
                                        through(3),
                                        directive("fuel_is_life", "refuel_mole"),
                                        directive("fuel_is_life", "fly_mole"),
                                        directive("fuel_is_life", "drill_down")));
                        pod.setDrilling(false);
                        pod.setPos(Vec3.atBottomCenterOf(colony.center()));
                        PodEvents.AFTER_TICK.invoker().afterTick(pod);
                        expectCompleted(helper, server, "chapter 4", both, through(4));
                        expectRoadAt(helper, server, second, 4);

                        // Chapter 5: haul ore in the bay (#853), sell it, then buy a part, which installs at once.
                        pod.tickCount = 0;
                        PodEvents.AFTER_TICK.invoker().afterTick(pod);
                        expectCompleted(helper, server, "an empty bay", both, through(4));
                        pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.IRONIUM));
                        pod.tickCount = 0;
                        PodEvents.AFTER_TICK.invoker().afterTick(pod);
                        expectCompleted(
                                helper,
                                server,
                                "ore in the bay",
                                both,
                                with(through(4), directive("every_sale_counts", "haul_ore")));
                        first.stopRiding();
                        pod.setPos(Vec3.atBottomCenterOf(terminal).add(2, 0, 2));
                        stand(helper, director, terminal);
                        helper.getLevel()
                                .setBlock(
                                        terminal,
                                        TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(),
                                        3);
                        first.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
                        expectDone(
                                helper,
                                Terminals.act(first, terminal, OreProcessor.SELL_INVENTORY, new CompoundTag()),
                                "selling the ore");
                        expectCompleted(
                                helper,
                                server,
                                "selling",
                                both,
                                with(
                                        through(4),
                                        directive("every_sale_counts", "haul_ore"),
                                        directive("every_sale_counts", "sell_ore")));
                        helper.getLevel()
                                .setBlock(
                                        terminal,
                                        TerminalTypes.UPGRADE_TERMINAL.block().defaultBlockState(),
                                        3);
                        CompoundTag args = new CompoundTag();
                        args.putString(UpgradeTerminal.TRACK_KEY, ComponentTrack.HULL.id());
                        args.putInt(UpgradeTerminal.TIER_KEY, 2); // tier 1 is crafted and not sold (#536)
                        // Tier 2 is sold over the crafted tier 1 (#1610).
                        PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.HULL, 1, charter));
                        expectDone(helper, Terminals.act(first, terminal, UpgradeTerminal.BUY, args), "buying a hull");
                        expectCompleted(helper, server, "chapter 5", both, through(5));
                        expectRoadAt(helper, server, second, 5);
                        helper.succeed();
                    } finally {
                        if (pod != null) {
                            pod.discard();
                        }
                        director.leave();
                        crew.leave();
                    }
                });
    }

    /** A fresh repair state with {@code types} repaired, in the order given: a terminal's prerequisite comes first. The caller puts the world's back. */
    static RepairState repairedFor(TerminalType... types) {
        RepairState fresh = new RepairState();
        for (TerminalType type : types) {
            type.parts().forEach(part -> fresh.insert(type, part));
        }
        return fresh;
    }

    /**
     * Runs {@code body} with the three terminals repaired in the world's repair state, and puts the world's own back before it
     * returns. Everything runs in the one tick, so no test running beside this one ever sees the swapped state.
     */
    private static void withTheTerminalsRepaired(MinecraftServer server, Runnable body) {
        WorldData.with(
                server,
                RepairState.TYPE,
                repairedFor(TerminalTypes.FUEL_PUMP, TerminalTypes.ORE_PROCESSOR, TerminalTypes.UPGRADE_TERMINAL),
                body);
    }

    static final Set<String> THREE_REPAIRS = Set.of(
            directive("back_online", "repair_fuel_pump"),
            directive("back_online", "repair_ore_processor"),
            directive("back_online", "repair_upgrade_terminal"));

    static Set<Identifier> completed(MinecraftServer server, ServerPlayer player) {
        return HandbookProgress.completedFor(server, player.getUUID());
    }

    /** A charter founded after the terminals were repaired is credited with the three repairs: they work for everyone, so there is nothing left to repair. */
    @GameTest
    public void aCharterFoundedAfterTheRepairsIsCreditedWithThem(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        RepairState world = RepairState.get(server);
        MockPlayer late = MockPlayers.join(helper, "Latecomer");
        try {
            foundCharter(helper, server, late);
            expectCompleted(helper, server, "founding before any credit", List.of(late.player()), Set.of());
            withTheTerminalsRepaired(server, () -> HandbookTriggers.creditRepairs(server, late.player()));
            expectCompleted(helper, server, "founding after the repairs", List.of(late.player()), THREE_REPAIRS);
            if (RepairState.get(server) != world) {
                throw helper.assertionException(
                        "the world's own repair state should be back in place after the credit");
            }
            helper.succeed();
        } finally {
            late.leave();
        }
    }

    static void foundCharter(GameTestHelper helper, MinecraftServer server, MockPlayer mock) {
        mock.player().setGameMode(GameType.SURVIVAL);
        if (Charters.found(server, mock.player().getUUID(), uniqueName()).isPresent()) {
            throw helper.assertionException("founding should succeed");
        }
    }

    /** The credit is idempotent: a second poll changes nothing, and it reaches only the charter of the player it is given. */
    @GameTest
    public void creditingTheRepairsTwiceCompletesThemOnceAndLeavesOtherChartersAlone(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer late = MockPlayers.join(helper, "Latecomer");
        MockPlayer bystander = MockPlayers.join(helper, "Bystander");
        try {
            foundCharter(helper, server, late);
            foundCharter(helper, server, bystander);
            Set<Identifier> bystanderBefore = Set.copyOf(completed(server, bystander.player()));
            withTheTerminalsRepaired(server, () -> {
                HandbookTriggers.creditRepairs(server, late.player());
                Set<Identifier> once = Set.copyOf(completed(server, late.player()));
                HandbookTriggers.creditRepairs(server, late.player());
                if (!once.equals(completed(server, late.player()))) {
                    throw helper.assertionException(
                            "a second credit should change nothing, got %s after %s",
                            completed(server, late.player()), once);
                }
            });
            expectCompleted(helper, server, "two credits", List.of(late.player()), THREE_REPAIRS);
            if (!bystanderBefore.equals(completed(server, bystander.player()))) {
                throw helper.assertionException(
                        "another charter should be untouched, got %s from %s",
                        completed(server, bystander.player()), bystanderBefore);
            }
            helper.succeed();
        } finally {
            late.leave();
            bystander.leave();
        }
    }

    /** A pilot and a terminal user on no charter earn only their own credit, nothing for the charter (#843), and nothing throws. */
    @GameTest
    public void aPilotAndATerminalUserOnNoCharterCompleteNothingForTheCharter(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer member = MockPlayers.join(helper, "Member");
        MockPlayer drifter = MockPlayers.join(helper, "Drifter");
        PodEntity pod = null;
        try {
            foundCharter(helper, server, member);
            drifter.player().setGameMode(GameType.SURVIVAL);
            Set<Identifier> memberBefore = Set.copyOf(completed(server, member.player()));
            Charter charter =
                    Charters.charterOfOrThrow(server, member.player().getUUID()).orElseThrow();
            for (TerminalType type : List.of(
                    TerminalTypes.FUEL_PUMP,
                    TerminalTypes.ORE_PROCESSOR,
                    TerminalTypes.UPGRADE_TERMINAL,
                    HangarTerminal.TYPE)) {
                fireRepaired(server, type, charter, drifter.player());
                for (Identifier action : List.of(
                        FuelPump.BUY,
                        FuelPump.FILL,
                        OreProcessor.SELL_CARGO,
                        OreProcessor.SELL_INVENTORY,
                        UpgradeTerminal.BUY,
                        HangarTerminal.ASSEMBLE_MOLE)) {
                    TerminalEvents.ACTED.invoker().onActed(server, type, drifter.player(), action);
                }
            }
            pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
            if (!drifter.player().startRiding(pod, true, false)) {
                throw helper.assertionException("the player should board the pod");
            }
            pod.tickCount = 0;
            PodEvents.AFTER_TICK.invoker().afterTick(pod);
            Set<Identifier> drifterOwn = Set.of(
                    id(directive("back_online", "repair_upgrade_terminal")),
                    id(directive("back_online", "repair_fuel_pump")),
                    id(directive("back_online", "repair_ore_processor")),
                    id(directive("fuel_is_life", "refuel_mole")),
                    id(directive("every_sale_counts", "install_component")),
                    id(directive("every_sale_counts", "sell_ore")),
                    id(directive("every_sale_counts", "buy_component")),
                    id(directive("meet_the_mole", "board_mole")),
                    id(directive("meet_the_mole", "repair_mole")));
            Set<Identifier> memberNew = new java.util.HashSet<>(completed(server, member.player()));
            memberNew.removeAll(memberBefore);
            if (!drifterOwn.equals(completed(server, drifter.player())) || !memberNew.isEmpty()) {
                throw helper.assertionException(
                        "the drifter earns only their own credit %s, has %s; the member has %s new",
                        drifterOwn, completed(server, drifter.player()), memberNew);
            }
            helper.succeed();
        } finally {
            if (pod != null) {
                pod.discard();
            }
            member.leave();
            drifter.leave();
        }
    }

    /** The pod poll runs on every {@code triggerPollTicks}th tick of the pod: a tick between two of them completes nothing. */
    @GameTest
    public void theBoardingPollSkipsATickThatIsNotAMultipleOfThePollInterval(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer pilot = MockPlayers.join(helper, "Pilot");
        PodEntity pod = null;
        try {
            foundCharter(helper, server, pilot);
            pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
            PodComponents.register(
                    pod,
                    Charters.charterOfOrThrow(server, pilot.player().getUUID())
                            .orElseThrow()
                            .id());
            if (!pilot.player().startRiding(pod, true, false)) {
                throw helper.assertionException("the player should board the pod");
            }
            int interval = HandbookTuning.DEFAULT.triggerPollTicks();
            if (interval < 2) {
                throw helper.assertionException("the test needs a poll interval above 1, got %s", interval);
            }
            pod.tickCount = 1;
            PodEvents.AFTER_TICK.invoker().afterTick(pod);
            pod.tickCount = interval + 1;
            PodEvents.AFTER_TICK.invoker().afterTick(pod);
            expectCompleted(helper, server, "ticks between polls", List.of(pilot.player()), Set.of());
            pod.tickCount = interval;
            PodEvents.AFTER_TICK.invoker().afterTick(pod);
            expectCompleted(
                    helper,
                    server,
                    "a poll tick",
                    List.of(pilot.player()),
                    Set.of(directive("meet_the_mole", "board_mole")));
            helper.succeed();
        } finally {
            if (pod != null) {
                pod.discard();
            }
            pilot.leave();
        }
    }

    private static final CompoundTag FUTURE = futureVersion();

    private static CompoundTag futureVersion() {
        CompoundTag future = new CompoundTag();
        future.putInt("version", 99);
        future.putString("shape", "from a later build");
        return future;
    }

    /** Every callback and the credit run once with the saved charters, then once with the saved progress, of a version this build cannot read. */
    @GameTest
    public void theCallbacksDoNotThrowOnUnreadableCharterOrProgressData(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer pilot = MockPlayers.join(helper, "Pilot");
        PodEntity pod = null;
        try {
            foundCharter(helper, server, pilot);
            pod = helper.spawn(PodRegistry.POD, 2, 1, 2);
            Charter charter =
                    Charters.charterOfOrThrow(server, pilot.player().getUUID()).orElseThrow();
            PodComponents.register(pod, charter.id());
            if (!pilot.player().startRiding(pod, true, false)) {
                throw helper.assertionException("the player should board the pod");
            }
            CharterData charters = CharterData.get(server);
            HandbookProgressData progress = HandbookProgressData.get(server);
            // Each swap lasts inside this one tick, so no other test sees it.
            PodEntity riddenPod = pod;
            Runnable callbacks = () -> {
                for (TerminalType type : List.of(
                        TerminalTypes.FUEL_PUMP,
                        TerminalTypes.ORE_PROCESSOR,
                        TerminalTypes.UPGRADE_TERMINAL,
                        HangarTerminal.TYPE)) {
                    fireRepaired(server, type, charter, pilot.player());
                    for (Identifier action : List.of(
                            FuelPump.BUY,
                            FuelPump.FILL,
                            OreProcessor.SELL_CARGO,
                            OreProcessor.SELL_INVENTORY,
                            UpgradeTerminal.BUY,
                            HangarTerminal.ASSEMBLE_MOLE)) {
                        TerminalEvents.ACTED.invoker().onActed(server, type, pilot.player(), action);
                    }
                }
                riddenPod.tickCount = 0;
                PodEvents.AFTER_TICK.invoker().afterTick(riddenPod);
                withTheTerminalsRepaired(server, () -> HandbookTriggers.creditRepairs(server, pilot.player()));
            };
            WorldData.with(
                    server,
                    CharterData.TYPE,
                    CharterData.CODEC.parse(NbtOps.INSTANCE, FUTURE).getOrThrow(),
                    callbacks);
            WorldData.with(
                    server,
                    HandbookProgressData.TYPE,
                    HandbookProgressData.CODEC.parse(NbtOps.INSTANCE, FUTURE).getOrThrow(),
                    callbacks);
            if (CharterData.get(server) != charters || HandbookProgressData.get(server) != progress) {
                throw helper.assertionException("the saved data should be back in place");
            }
            expectCompleted(helper, server, "unreadable data", List.of(pilot.player()), Set.of());
            helper.succeed();
        } finally {
            if (pod != null) {
                pod.discard();
            }
            pilot.leave();
        }
    }

    private static final Identifier BEFORE_THE_POLL =
            Identifier.fromNamespaceAndPath("deepcharter-test", "before_the_handbook_poll");
    private static final Identifier AFTER_THE_POLL =
            Identifier.fromNamespaceAndPath("deepcharter-test", "after_the_handbook_poll");
    /** The last server tick on which the swap below may happen, or -1 when it is not armed. It runs out by itself, so a test that times out leaves nothing armed. */
    private static final AtomicInteger ARMED_UNTIL = new AtomicInteger(-1);
    /** A GameTest environment of its own: the batches run one after another, so nothing else runs while the real listener sees the swapped state. */
    private static final String ALONE = "deepcharter-test:alone";

    private static @Nullable RepairState worldsRepairs;

    // The handbook's own END_SERVER_TICK listener is in the default phase: the swap goes in just before it and comes
    // out just after it,
    // on the one tick, so no other test sees the repaired state.
    static {
        Event<ServerTickEvents.EndTick> endTick = ServerTickEvents.END_SERVER_TICK;
        endTick.addPhaseOrdering(BEFORE_THE_POLL, Event.DEFAULT_PHASE);
        endTick.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER_THE_POLL);
        endTick.register(BEFORE_THE_POLL, server -> {
            if (server.getTickCount() <= ARMED_UNTIL.get()
                    && server.getTickCount() % HandbookTuning.DEFAULT.triggerPollTicks() == 0) {
                worldsRepairs = RepairState.get(server);
                // world-data: listener-phase swap
                server.getDataStorage()
                        .set(
                                RepairState.TYPE,
                                repairedFor(
                                        TerminalTypes.FUEL_PUMP,
                                        TerminalTypes.ORE_PROCESSOR,
                                        TerminalTypes.UPGRADE_TERMINAL));
            }
        });
        endTick.register(AFTER_THE_POLL, server -> {
            if (worldsRepairs != null) {
                // world-data: listener-phase swap
                server.getDataStorage().set(RepairState.TYPE, worldsRepairs);
                worldsRepairs = null;
                ARMED_UNTIL.set(-1);
            }
        });
    }

    /**
     * The server tick listener that {@code HandbookTriggers.init()} registers credits a charter founded after the repairs, on a tick
     * that is a multiple of {@code triggerPollTicks}: the repaired state is in place for that tick only, and nobody is credited before.
     * The listener credits every online player, so the test runs in an environment of its own, in a batch of its own, with no other
     * test's player online; and the swap is armed for the next poll tick only, so a timeout leaves it disarmed.
     */
    @GameTest(maxTicks = 100, environment = ALONE)
    public void theServerTickListenerCreditsTheRepairsOnAPollTick(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        RepairState world = RepairState.get(server);
        MockPlayer late = MockPlayers.join(helper, "Latecomer");
        foundCharter(helper, server, late);
        expectCompleted(helper, server, "founding before the poll", List.of(late.player()), Set.of());
        ARMED_UNTIL.set(server.getTickCount() + HandbookTuning.DEFAULT.triggerPollTicks());
        helper.succeedWhen(() -> {
            expectCompleted(helper, server, "a poll tick", List.of(late.player()), THREE_REPAIRS);
            if (RepairState.get(server) != world || worldsRepairs != null) {
                throw helper.assertionException(
                        "the world's own repair state should be back in place after the poll tick");
            }
        });
    }

    private static HangarData foundedHangar() {
        CompoundTag saved = ((CompoundTag) HangarData.CODEC
                        .encodeStart(NbtOps.INSTANCE, new HangarData())
                        .getOrThrow())
                .copy();
        saved.putBoolean("founded", true);
        return HangarData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
    }

    /**
     * A charter that came after the founding charter repairs no Mole: it assembles one at the hangar from four parts,
     * and the assembly completes "Repair the Mole".
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aLateCharterCompletesRepairTheMoleByAssemblingOneAtTheHangar(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        BlockPos anchor = Colony.anchor(server, ColonyAnchor.HANGAR)
                .orElseThrow(() -> helper.assertionException("the colony was not built when the server started"));
        FarChunks.awaitEntityTicking(helper, server.overworld(), anchor, () -> {
            MockPlayer buyer = MockPlayers.join(helper, "Buyer");
            AABB bay = new AABB(anchor).inflate(HangarTuning.DEFAULT.bayRadius() + 4);
            Set<UUID> before = new HashSet<>();
            server.overworld().getEntitiesOfClass(PodEntity.class, bay).forEach(pod -> before.add(pod.getUUID()));
            // Everything runs inside this one tick, so no other test sees the swapped records.
            WorldData.swap(server)
                    .with(HangarData.TYPE, foundedHangar())
                    .with(RepairState.TYPE, new RepairState())
                    .with(Serials.TYPE, new Serials())
                    .run(() -> {
                        try {
                            foundCharter(helper, server, buyer);
                            if (Charters.deposit(
                                            server,
                                            Charters.charterOfOrThrow(
                                                            server,
                                                            buyer.player().getUUID())
                                                    .orElseThrow()
                                                    .id(),
                                            100_000)
                                    .isPresent()) {
                                throw helper.assertionException("depositing should succeed");
                            }
                            for (Item part : HangarTerminal.TYPE.parts()) {
                                RepairState.get(server).insert(HangarTerminal.TYPE, part);
                                buyer.player().getInventory().add(new ItemStack(part));
                            }
                            BlockPos console = helper.absolutePos(TERMINAL);
                            helper.getLevel()
                                    .setBlock(
                                            console, HangarTerminal.TYPE.block().defaultBlockState(), 3);
                            stand(helper, buyer, console);
                            expectCompleted(helper, server, "joining late", List.of(buyer.player()), Set.of());
                            expectDone(
                                    helper,
                                    Terminals.act(
                                            buyer.player(), console, HangarTerminal.ASSEMBLE_MOLE, new CompoundTag()),
                                    "assembling a Mole");
                            expectCompleted(
                                    helper,
                                    server,
                                    "assembling a Mole",
                                    List.of(buyer.player()),
                                    Set.of(directive("meet_the_mole", "repair_mole")));
                            helper.succeed();
                        } finally {
                            server.overworld().getEntitiesOfClass(PodEntity.class, bay).stream()
                                    .filter(pod -> !before.contains(pod.getUUID()))
                                    .forEach(PodEntity::discard);
                            buyer.leave();
                        }
                    });
        });
    }
}
