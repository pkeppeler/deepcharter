package io.github.pkeppeler.deepcharter.handbook;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/**
 * One chapter of the Employee Handbook, loaded from {@code data/<namespace>/deepcharter/handbook_chapter/<name>.json}. Chapters
 * show in {@code order}, ties broken by id. Each directive is completed by the advancement with the same id: see
 * {@link Directives}.
 *
 * @param order      where the chapter stands in the handbook, lowest first
 * @param title      the chapter title
 * @param directives what the chapter asks of the crew, in the order shown; never empty, ids unique
 * @param pages      for text page {@code n} of the chapter (from 1), the directive that binds it into the book once
 *                   done: the entry at {@code n - 1}. Empty: every text page is bound while the chapter is open.
 */
public record HandbookChapter(int order, Component title, List<Entry> directives, List<Identifier> pages) {
    public static final Codec<HandbookChapter> CODEC = RecordCodecBuilder.<HandbookChapter>create(instance ->
                    instance.group(
                                    Codec.INT.fieldOf("order").forGetter(HandbookChapter::order),
                                    ComponentSerialization.CODEC
                                            .fieldOf("title")
                                            .forGetter(HandbookChapter::title),
                                    Entry.CODEC.listOf().fieldOf("directives").forGetter(HandbookChapter::directives),
                                    Identifier.CODEC
                                            .listOf()
                                            .optionalFieldOf("pages", List.of())
                                            .forGetter(HandbookChapter::pages))
                            .apply(instance, HandbookChapter::new))
            .validate(HandbookChapter::validate);

    public HandbookChapter {
        directives = List.copyOf(directives);
        pages = List.copyOf(pages);
    }

    /** A chapter whose text pages are all bound while it is open. */
    // test-seam: tests build chapters and steps with no lines or pages of their own
    public HandbookChapter(int order, Component title, List<Entry> directives) {
        this(order, title, directives, List.of());
    }

    /**
     * One directive: its id, which is also the id of its advancement, the line the handbook shows, and what the step
     * asks the player to obtain or craft, one slot each (never the ingredients of one). {@code targets} is for the
     * quest map's index card only, where a click opens the shown item's recipe: nothing here takes the items.
     * The rest words the objective line (ADR 0208): {@code places} is where the step is done, the first that resolves
     * taking the arrow; {@code aboard} says it is done from a pod's seat; {@code keys} are the bindings its line names,
     * without their {@code key.}, in the order of its {@code %s}; {@code beforeCharter} says a player takes it before
     * they sign on.
     */
    public record Entry(
            Identifier id,
            Component text,
            List<TargetSlot> targets,
            List<ObjectivePlace> places,
            boolean aboard,
            List<String> keys,
            boolean beforeCharter) {
        public static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Identifier.CODEC.fieldOf("id").forGetter(Entry::id),
                        ComponentSerialization.CODEC.fieldOf("text").forGetter(Entry::text),
                        TargetSlot.CODEC
                                .listOf()
                                .optionalFieldOf("targets", List.of())
                                .forGetter(Entry::targets),
                        ObjectivePlace.CODEC
                                .listOf()
                                .optionalFieldOf("places", List.of())
                                .forGetter(Entry::places),
                        Codec.BOOL.optionalFieldOf("aboard", false).forGetter(Entry::aboard),
                        Codec.STRING.listOf().optionalFieldOf("keys", List.of()).forGetter(Entry::keys),
                        Codec.BOOL.optionalFieldOf("before_charter", false).forGetter(Entry::beforeCharter))
                .apply(instance, Entry::new));

        public Entry {
            targets = List.copyOf(targets);
            places = List.copyOf(places);
            keys = List.copyOf(keys);
        }

        /** A step with a line of no keys and no place. */
        // test-seam: tests build chapters and steps with no lines or pages of their own
        public Entry(Identifier id, Component text, List<TargetSlot> targets) {
            this(id, text, targets, List.of(), false, List.of(), false);
        }
    }

    /**
     * What one slot of an index card asks for: {@code count} of one item ({@link Target}), or {@code count} of any one
     * of several ({@link AnyOf}), like a BetterQuesting task.
     */
    public sealed interface TargetSlot permits Target, AnyOf {
        Codec<TargetSlot> CODEC = RecordCodecBuilder.<RawSlot>create(instance -> instance.group(
                                Identifier.CODEC.optionalFieldOf("item").forGetter(RawSlot::item),
                                Choice.CODEC.listOf().optionalFieldOf("any_of").forGetter(RawSlot::anyOf),
                                Codec.intRange(1, Integer.MAX_VALUE)
                                        .fieldOf("count")
                                        .forGetter(RawSlot::count))
                        .apply(instance, RawSlot::new))
                .flatXmap(RawSlot::toSlot, slot -> DataResult.success(RawSlot.of(slot)));

        int count();

        /** The items the slot accepts, in the order the card cycles through them; empty when none is registered. */
        List<Item> items();
    }

    /** {@code count} of {@code item}, which the player is asked to obtain or craft, for the step that lists it. */
    public record Target(Identifier item, int count) implements TargetSlot {
        @Override
        public List<Item> items() {
            return new Choice(item, false).items();
        }
    }

    /** {@code count} held in all of any of {@code choices}: the step is done by whichever the player gets first. */
    public record AnyOf(List<Choice> choices, int count) implements TargetSlot {
        public AnyOf {
            choices = List.copyOf(choices);
        }

        @Override
        public List<Item> items() {
            Set<Item> items = new LinkedHashSet<>();
            choices.forEach(choice -> items.addAll(choice.items()));
            return List.copyOf(items);
        }
    }

    /** An item id, or an item tag when {@code tag}: written {@code "minecraft:torch"} or {@code "#minecraft:logs"}. */
    public record Choice(Identifier id, boolean tag) {
        public static final Codec<Choice> CODEC = Codec.STRING.comapFlatMap(
                text -> text.startsWith("#")
                        ? Identifier.read(text.substring(1)).map(id -> new Choice(id, true))
                        : Identifier.read(text).map(id -> new Choice(id, false)),
                choice -> (choice.tag ? "#" : "") + choice.id);

        /** The items this choice names: the item, or each member of the tag. */
        public List<Item> items() {
            if (!tag) {
                // registry-lookup: a chapter file names the item
                return BuiltInRegistries.ITEM.getOptional(id).map(List::of).orElse(List.of());
            }
            // registry-lookup: a chapter file names the tag
            return BuiltInRegistries.ITEM
                    .get(TagKey.create(Registries.ITEM, id))
                    .map(members -> members.stream().map(Holder::value).toList())
                    .orElse(List.of());
        }
    }

    /** A slot as written in a chapter: {@code item} or {@code any_of}, one of them, and a {@code count}. */
    private record RawSlot(Optional<Identifier> item, Optional<List<Choice>> anyOf, int count) {
        DataResult<TargetSlot> toSlot() {
            if (item.isPresent() == anyOf.isPresent()) {
                return DataResult.error(() -> "a target needs exactly one of item and any_of");
            }
            if (anyOf.isPresent()) {
                return anyOf.get().isEmpty()
                        ? DataResult.error(() -> "any_of needs at least one choice")
                        : DataResult.success(new AnyOf(anyOf.get(), count));
            }
            return DataResult.success(new Target(item.get(), count));
        }

        static RawSlot of(TargetSlot slot) {
            return switch (slot) {
                case Target target -> new RawSlot(Optional.of(target.item()), Optional.empty(), target.count());
                case AnyOf any -> new RawSlot(Optional.empty(), Optional.of(any.choices()), any.count());
            };
        }
    }

    private static DataResult<HandbookChapter> validate(HandbookChapter chapter) {
        if (chapter.directives.isEmpty()) {
            return DataResult.error(() -> "a handbook chapter needs at least one directive");
        }
        Set<Identifier> seen = new HashSet<>();
        for (Entry entry : chapter.directives) {
            if (!seen.add(entry.id())) {
                return DataResult.error(() -> "directive " + entry.id() + " appears twice in one chapter");
            }
        }
        return DataResult.success(chapter);
    }
}
