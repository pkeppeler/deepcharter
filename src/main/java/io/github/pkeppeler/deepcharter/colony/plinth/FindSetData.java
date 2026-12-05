package io.github.pkeppeler.deepcharter.colony.plinth;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Each charter's find sets (#1878), saved with the world and keyed by {@link CharterId}, so a charter keeps its sets
 * when it goes dormant: the finds placed on each plinth, where each set's plinth stands, the first colony's vault once
 * the layer 2 set has made it, and what came home from a wrecked pod's strongbox. It only records: {@link FindSets} is
 * what the rest of the mod calls.
 *
 * <p>The saved form has a {@link #VERSION}. Data of another version loads as unreadable, is written back unchanged, and
 * every use of it throws, so a newer world is never overwritten by an older build (ADR 0007).
 */
public final class FindSetData extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "find_sets");

    /** A find by its {@link Find#id}: an id this build does not know fails the decode; the data reads unreadable. */
    static final Codec<Find> FIND = Codec.STRING.comapFlatMap(
            id -> Find.byId(id).map(DataResult::success).orElseGet(() -> DataResult.error(() -> "no find " + id)),
            Find::id);

    static final Codec<FindKind> KIND = Codec.STRING.comapFlatMap(
            id -> FindKind.byId(id)
                    .map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "no find kind " + id)),
            FindKind::id);

    /**
     * The first colony's vault (#1878), made when a charter completes the layer 2 set.
     *
     * @param pos    where its door stands, in the campaign level, inside layer 2
     * @param built  whether its room has been carved: it is carved when its chunk is next loaded
     * @param opened whether a member has opened it; an opened vault is empty and leaves the scanner
     */
    public record Vault(GlobalPos pos, boolean built, boolean opened) {
        static final Codec<Vault> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        GlobalPos.CODEC.fieldOf("pos").forGetter(Vault::pos),
                        Codec.BOOL.fieldOf("built").forGetter(Vault::built),
                        Codec.BOOL.fieldOf("opened").forGetter(Vault::opened))
                .apply(instance, Vault::new));
    }

    /** One set's plinth and what is on it. */
    private record SetEntry(FindKind kind, List<Find> placed, Optional<GlobalPos> plinth) {
        static final Codec<SetEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        KIND.fieldOf("kind").forGetter(SetEntry::kind),
                        FIND.listOf().fieldOf("placed").forGetter(SetEntry::placed),
                        GlobalPos.CODEC.optionalFieldOf("plinth").forGetter(SetEntry::plinth))
                .apply(instance, SetEntry::new));
    }

    private record Entry(CharterId charter, List<SetEntry> sets, Optional<Vault> vault, List<ItemStack> returns) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        CharterId.CODEC.fieldOf("charter").forGetter(Entry::charter),
                        SetEntry.CODEC.listOf().fieldOf("sets").forGetter(Entry::sets),
                        Vault.CODEC.optionalFieldOf("vault").forGetter(Entry::vault),
                        ItemStack.CODEC.listOf().fieldOf("returns").forGetter(Entry::returns))
                .apply(instance, Entry::new));
    }

    /** One charter's sets, as held in memory. */
    private static final class Sets {
        final Map<FindKind, Set<Find>> placed = new EnumMap<>(FindKind.class);
        final Map<FindKind, GlobalPos> plinths = new EnumMap<>(FindKind.class);
        Optional<Vault> vault = Optional.empty();
        final List<ItemStack> returns = new ArrayList<>();

        Entry entry(CharterId charter) {
            List<SetEntry> sets = new ArrayList<>();
            for (FindKind kind : FindKind.values()) {
                Set<Find> on = placed.getOrDefault(kind, Set.of());
                GlobalPos plinth = plinths.get(kind);
                if (!on.isEmpty() || plinth != null) {
                    sets.add(new SetEntry(kind, List.copyOf(on), Optional.ofNullable(plinth)));
                }
            }
            return new Entry(
                    charter, sets, vault, returns.stream().map(ItemStack::copy).toList());
        }

        static Sets of(Entry entry) {
            Sets sets = new Sets();
            for (SetEntry set : entry.sets()) {
                Set<Find> on = EnumSet.noneOf(Find.class);
                on.addAll(set.placed());
                sets.placed.put(set.kind(), on);
                set.plinth().ifPresent(pos -> sets.plinths.put(set.kind(), pos));
            }
            sets.vault = entry.vault();
            entry.returns().forEach(stack -> sets.returns.add(stack.copy()));
            return sets;
        }
    }

    private static final Codec<Versioned<List<Entry>>> VERSIONED_CODEC =
            Versioned.codec(VERSION, Entry.CODEC.listOf().fieldOf("charters"));

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<FindSetData> CODEC = VERSIONED_CODEC.xmap(FindSetData::new, FindSetData::versioned);
    // Datafixer type: as for NotesData, our data carries its own version, so vanilla's fixers find nothing to fix.
    public static final SavedDataType<FindSetData> TYPE =
            new SavedDataType<>(ID, FindSetData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Map<CharterId, Sets>> state;

    public FindSetData() {
        this.state = SavedState.fresh(ID, VERSION, new LinkedHashMap<>());
    }

    private FindSetData(Versioned<List<Entry>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, entries -> {
            Map<CharterId, Sets> sets = new LinkedHashMap<>();
            entries.forEach(entry -> sets.put(entry.charter(), Sets.of(entry)));
            return sets;
        });
    }

    /** The world's find sets. Call on the server thread. */
    public static FindSetData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** False (logged once) when the saved data is of a version this build cannot read: every other method throws. */
    public boolean isReadable() {
        return state.isReadable();
    }

    /** The finds {@code charter} has placed of {@code kind}'s set, in set order. */
    public Set<Find> placed(CharterId charter, FindKind kind) {
        Sets sets = state.orThrow().get(charter);
        Set<Find> on = EnumSet.noneOf(Find.class);
        if (sets != null) {
            on.addAll(sets.placed.getOrDefault(kind, Set.of()));
        }
        return on;
    }

    /** Whether {@code charter} has placed every find of {@code kind}. */
    public boolean complete(CharterId charter, FindKind kind) {
        return placed(charter, kind).containsAll(Find.of(kind));
    }

    /** Where {@code charter}'s plinth of {@code kind} stands, once a find is on it. */
    public Optional<GlobalPos> plinth(CharterId charter, FindKind kind) {
        Sets sets = state.orThrow().get(charter);
        return sets == null ? Optional.empty() : Optional.ofNullable(sets.plinths.get(kind));
    }

    /** Records {@code find} on {@code charter}'s plinth of its kind at {@code plinth}. False when it already was. */
    boolean place(CharterId charter, Find find, GlobalPos plinth) {
        Sets sets = state.orThrow().computeIfAbsent(charter, ignored -> new Sets());
        sets.plinths.put(find.kind(), plinth);
        boolean added = sets.placed
                .computeIfAbsent(find.kind(), ignored -> EnumSet.noneOf(Find.class))
                .add(find);
        setDirty();
        return added;
    }

    /** Moves {@code charter}'s plinth of {@code kind} to {@code plinth}, keeping what was placed. */
    void movePlinth(CharterId charter, FindKind kind, GlobalPos plinth) {
        state.orThrow().computeIfAbsent(charter, ignored -> new Sets()).plinths.put(kind, plinth);
        setDirty();
    }

    /** The charter's vault, once its layer 2 set made one. */
    public Optional<Vault> vault(CharterId charter) {
        Sets sets = state.orThrow().get(charter);
        return sets == null ? Optional.empty() : sets.vault;
    }

    /** Every charter's vault that is not built yet, for the chunk-load hook. */
    Map<CharterId, Vault> unbuiltVaults() {
        Map<CharterId, Vault> unbuilt = new LinkedHashMap<>();
        state.orThrow()
                .forEach((charter, sets) ->
                        sets.vault.filter(vault -> !vault.built()).ifPresent(vault -> unbuilt.put(charter, vault)));
        return unbuilt;
    }

    /** The chunks every charter's vault holds, so a new one takes another. */
    Set<ChunkPos> vaultChunks() {
        Set<ChunkPos> taken = new HashSet<>();
        state.orThrow()
                .values()
                .forEach(sets -> sets.vault.ifPresent(
                        vault -> taken.add(ChunkPos.containing(vault.pos().pos()))));
        return taken;
    }

    /** The charter whose vault's door is at {@code pos}, if any. */
    Optional<CharterId> vaultAt(GlobalPos pos) {
        return state.orThrow().entrySet().stream()
                .filter(entry ->
                        entry.getValue().vault.filter(v -> v.pos().equals(pos)).isPresent())
                .map(Map.Entry::getKey)
                .findFirst();
    }

    void setVault(CharterId charter, Vault vault) {
        state.orThrow().computeIfAbsent(charter, ignored -> new Sets()).vault = Optional.of(vault);
        setDirty();
    }

    void addReturns(CharterId charter, List<ItemStack> stacks) {
        List<ItemStack> into = state.orThrow().computeIfAbsent(charter, ignored -> new Sets()).returns;
        stacks.stream().filter(stack -> !stack.isEmpty()).forEach(stack -> into.add(stack.copy()));
        setDirty();
    }

    /** Empties and returns what waits at the pit bell for {@code charter}. */
    List<ItemStack> takeReturns(CharterId charter) {
        Sets sets = state.orThrow().get(charter);
        if (sets == null || sets.returns.isEmpty()) {
            return List.of();
        }
        List<ItemStack> taken = List.copyOf(sets.returns);
        sets.returns.clear();
        setDirty();
        return taken;
    }

    /** The position {@code pos} names in the campaign level, as the plinth and the vault are saved. */
    static GlobalPos at(ResourceKey<Level> level, BlockPos pos) {
        return GlobalPos.of(level, pos.immutable());
    }

    private Versioned<List<Entry>> versioned() {
        return state.versioned(all -> all.entrySet().stream()
                .map(entry -> entry.getValue().entry(entry.getKey()))
                .toList());
    }
}
