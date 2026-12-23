package io.github.pkeppeler.deepcharter.scanner.explored;

import io.github.pkeppeler.deepcharter.DeepCharter;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * One player's explored map on disk: {@code <world>/deepcharter/explored/<uuid>.dat}, an uncompressed NBT file, as its
 * cubes are packed already. It is not in the player's own save, which the server thread writes whole on every autosave.
 *
 * <p>It keeps what the file holds, so the server thread hands over only what changed ({@link ExploredMap#takeChanges});
 * the packed bytes are the map's own arrays, never copied. Used on {@link ExploredMaps}' thread alone.
 */
final class ExploredFile {
    static final int VERSION = 1;

    private static final String VERSION_KEY = "version";

    private final Path file;
    private List<Reading> readings = List.of();
    private final Map<ResourceKey<Level>, Long2ObjectOpenHashMap<ExploredSection.Snapshot>> levels = new HashMap<>();

    ExploredFile(Path file) {
        this.file = file;
    }

    /** A file this build cannot read: another version, or one that does not parse. */
    static final class UnreadableException extends IOException {
        private static final long serialVersionUID = 1L;

        UnreadableException(String message, Throwable cause) {
            super(message, cause);
        }

        UnreadableException(String message) {
            super(message);
        }
    }

    /** A file of another version: a good one, so the copy before it is no better. */
    static final class OtherVersionException extends IOException {
        private static final long serialVersionUID = 1L;

        OtherVersionException(String message) {
            super(message);
        }
    }

    /**
     * The map in the file. When that is missing or damaged, the map in the copy the save before it left, with a damaged
     * file put aside; a new map when there is neither.
     */
    ExploredMap read(HolderGetter<Block> blocks) throws IOException {
        Path before = beside("_old");
        if (!Files.exists(before)) {
            return Files.exists(file) ? read(file, blocks) : new ExploredMap();
        }
        if (Files.exists(file)) {
            try {
                return read(file, blocks);
            } catch (UnreadableException e) {
                DeepCharter.LOGGER.warn("An explored map is damaged, its last copy is read", e);
            }
        } else {
            DeepCharter.LOGGER.warn("The explored map {} is missing, its last copy is read", file);
        }
        ExploredMap map = read(before, blocks);
        if (Files.exists(file)) {
            // The next save would put it in the good copy's place before the new file is in its own.
            Files.move(file, beside("_damaged"), StandardCopyOption.REPLACE_EXISTING);
        }
        return map;
    }

    private Path beside(String suffix) {
        return file.resolveSibling(file.getFileName() + suffix);
    }

    private ExploredMap read(Path from, HolderGetter<Block> blocks) throws IOException {
        CompoundTag tag;
        try {
            tag = NbtIo.read(from);
        } catch (IOException | RuntimeException e) {
            throw new UnreadableException(from + " does not parse", e);
        }
        if (tag == null) {
            throw new UnreadableException(from + " holds no data");
        }
        int version = tag.getIntOr(VERSION_KEY, 0);
        if (version != VERSION) {
            throw new OtherVersionException(from + " has version " + version + ", this build reads " + VERSION);
        }
        try {
            return decode(tag, blocks);
        } catch (RuntimeException e) {
            throw new UnreadableException(from + " does not parse", e);
        }
    }

    private ExploredMap decode(CompoundTag tag, HolderGetter<Block> blocks) {
        levels.clear();
        ReadingTable table = new ReadingTable();
        ListTag saved = tag.getListOrEmpty("readings");
        // Two saved readings become one only when a block of theirs is gone, so a number may move.
        int[] numbers = new int[saved.size() + 1];
        for (int i = 0; i < saved.size(); i++) {
            numbers[i + 1] = table.number(reading(saved.getCompoundOrEmpty(i), blocks));
        }
        readings = table.inOrder();
        ExploredMap map = new ExploredMap(table, ExploredMap.MAX_BYTES);
        CompoundTag savedLevels = tag.getCompoundOrEmpty("levels");
        for (String name : savedLevels.keySet()) {
            ResourceKey<Level> level = ResourceKey.create(Registries.DIMENSION, Identifier.parse(name));
            CompoundTag of = savedLevels.getCompoundOrEmpty(name);
            long[] keys = of.getLongArray("sections").orElseThrow();
            long[] seen = of.getLongArray("seen").orElseThrow();
            int[] sizes = of.getIntArray("sizes").orElseThrow();
            byte[] cells = of.getByteArray("cells").orElseThrow();
            Long2ObjectOpenHashMap<ExploredSection.Snapshot> sections = new Long2ObjectOpenHashMap<>(keys.length);
            int at = 0;
            for (int i = 0; i < keys.length; i++) {
                byte[] packed = new byte[sizes[i]];
                System.arraycopy(cells, at, packed, 0, packed.length);
                at += packed.length;
                packed = ExploredSection.renumber(packed, numbers);
                sections.put(keys[i], ExploredSection.Snapshot.of(packed, seen[i]));
                map.load(level, keys[i], packed, seen[i]);
            }
            levels.put(level, sections);
        }
        return map;
    }

    /**
     * Takes in {@code changes} and writes the file. The one before it stays beside it, so a crash at any moment leaves a
     * whole one, under its own name or as that copy, and {@link #read(HolderGetter)} finds either.
     */
    void write(ExploredMap.Changes changes) throws IOException {
        readings = changes.readings();
        changes.written()
                .forEach((at, section) -> levels.computeIfAbsent(at.level(), any -> new Long2ObjectOpenHashMap<>())
                        .put(
                                at.section(),
                                ExploredSection.Snapshot.of(section.packed().get(), section.seenAt())));
        for (ExploredMap.At at : changes.dropped()) {
            Long2ObjectOpenHashMap<ExploredSection.Snapshot> sections = levels.get(at.level());
            if (sections != null) {
                sections.remove(at.section());
            }
        }
        Files.createDirectories(file.resolveSibling("."));
        Path fresh = beside("_new");
        NbtIo.write(encode(), fresh);
        Util.safeReplaceFile(file, fresh, beside("_old"));
    }

    private CompoundTag encode() {
        CompoundTag tag = new CompoundTag();
        tag.putInt(VERSION_KEY, VERSION);
        ListTag saved = new ListTag();
        for (Reading reading : readings) {
            CompoundTag entry = new CompoundTag();
            entry.putInt("kind", reading.kind().id());
            entry.put("state", NbtUtils.writeBlockState(reading.state()));
            saved.add(entry);
        }
        tag.put("readings", saved);
        CompoundTag savedLevels = new CompoundTag();
        levels.forEach((level, sections) -> savedLevels.put(level.identifier().toString(), encode(sections)));
        tag.put("levels", savedLevels);
        return tag;
    }

    private static CompoundTag encode(Long2ObjectOpenHashMap<ExploredSection.Snapshot> sections) {
        long[] keys = new long[sections.size()];
        long[] seen = new long[keys.length];
        int[] sizes = new int[keys.length];
        byte[] cells = new byte
                [sections.values().stream()
                        .mapToInt(section -> section.packed().get().length)
                        .sum()];
        int at = 0;
        int i = 0;
        for (Long2ObjectMap.Entry<ExploredSection.Snapshot> entry : sections.long2ObjectEntrySet()) {
            byte[] bytes = entry.getValue().packed().get();
            keys[i] = entry.getLongKey();
            seen[i] = entry.getValue().seenAt();
            sizes[i++] = bytes.length;
            System.arraycopy(bytes, 0, cells, at, bytes.length);
            at += bytes.length;
        }
        CompoundTag tag = new CompoundTag();
        tag.putLongArray("sections", keys);
        tag.putLongArray("seen", seen);
        tag.putIntArray("sizes", sizes);
        tag.putByteArray("cells", cells);
        return tag;
    }

    private static Reading reading(CompoundTag entry, HolderGetter<Block> blocks) {
        int id = entry.getIntOr("kind", -1);
        Reading.Kind kind =
                Reading.Kind.byId(id).orElseThrow(() -> new IllegalArgumentException("no reading has the kind " + id));
        CompoundTag saved = entry.getCompoundOrEmpty("state");
        BlockState state = NbtUtils.readBlockState(blocks, saved);
        // Air is written with no name.
        Optional<String> name = saved.getString("Name").filter(block -> !block.equals("minecraft:air"));
        if (state.isAir() && name.isPresent()) {
            // A block this build does not have: what was seen there was solid, so it stays rock.
            DeepCharter.LOGGER.warn("An explored map names the unknown block {}: it is shown as stone", name.get());
            return new Reading(Reading.Kind.ROCK, Blocks.STONE.defaultBlockState());
        }
        return new Reading(kind, state);
    }
}
