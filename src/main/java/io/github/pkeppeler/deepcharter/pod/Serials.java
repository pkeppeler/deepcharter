package io.github.pkeppeler.deepcharter.pod;

import com.mojang.serialization.Codec;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * The serial numbers of pods and parts, saved with the world: one counter for each prefix, so the pods are {@code MOLE-0001},
 * {@code MOLE-0002} and the drills are {@code DRILL-0001}. A serial is never reused, and the numbers of the
 * wrecks of lore ({@link #FAMOUS_PROSPECTOR}, {@link #FAMOUS_HAULER}, {@link #FAMOUS_MOLE}) are never issued.
 *
 * <p>The saved form has a {@link #VERSION}. Data of another version loads as unreadable, is written back unchanged, and
 * handing out a serial then throws, so a newer world is never overwritten by an older build.
 */
public final class Serials extends SavedData {
    public static final int VERSION = 1;
    /**
     * The number of the wreck that lies at the site nearest the Conduit. It is the lore wreck's from the day the world is made, so
     * {@link #next} never hands it out, and a restore of that wreck registers it under this serial (ADR 0027).
     */
    public static final String FAMOUS_PROSPECTOR = "PROSPECTOR-0002";

    /**
     * The number of the first Hauler at the head of Convoy Nine (#2550), kept for it as {@link #FAMOUS_PROSPECTOR}
     * is.
     */
    public static final String FAMOUS_HAULER = "HAULER-0009";

    /** Hal Brennan's Mole (#2760), which lies in Black Water and is no pod: no player's is ever numbered so. */
    // test-seam: a test counts to it
    public static final String FAMOUS_MOLE = "MOLE-0117";

    /** The serials of lore, which {@link #next} never issues. */
    private static final Set<String> LORE = Set.of(FAMOUS_PROSPECTOR, FAMOUS_HAULER, FAMOUS_MOLE);

    private static final String CLAIMED = "claimed:";
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "serials");
    private static final Codec<Versioned<Map<String, Integer>>> VERSIONED_CODEC =
            Versioned.codec(VERSION, Codec.unboundedMap(Codec.STRING, Codec.INT).fieldOf("issued"));

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<Serials> CODEC = VERSIONED_CODEC.xmap(Serials::new, Serials::versioned);
    // Datafixer type: vanilla applies it to saved data it reads. Ours has a version of its own, so the vanilla fixers
    // find nothing to fix.
    public static final SavedDataType<Serials> TYPE =
            new SavedDataType<>(ID, Serials::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    /** How many serials of each prefix have been handed out. */
    private final SavedState<Map<String, Integer>> state;

    public Serials() {
        this.state = SavedState.fresh(ID, VERSION, new TreeMap<>());
    }

    private Serials(Versioned<Map<String, Integer>> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, TreeMap::new);
    }

    /** The world's serials. Call on the server thread. */
    public static Serials get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    /** False (logged once) when the saved serials are of a version this build cannot read, so {@link #next} throws. Check it on a gameplay path. */
    public boolean isReadable() {
        return state.isReadable();
    }

    /** The next serial of {@code prefix}, such as {@code MOLE-0001}. Throws if the saved serials are unreadable. */
    public String next(String prefix) {
        Map<String, Integer> issued = state.orThrow();
        if (prefix.isBlank() || prefix.contains(":")) {
            throw new IllegalArgumentException("a serial needs a prefix with no colon, got '" + prefix + "'");
        }
        int number = issued.getOrDefault(prefix, 0) + 1;
        if (LORE.contains(format(prefix, number))) {
            number++;
        }
        issued.put(prefix, number);
        setDirty();
        return format(prefix, number);
    }

    /**
     * Records that a charter registered the wreck of lore that {@code serial} is kept for: a number is held once in the
     * world, so a second claim throws. The claim is a count under a key no prefix can have (a prefix has no colon), so
     * the saved shape is still version 1. Throws if the saved serials are unreadable, and for any other serial.
     */
    public void claim(String serial) {
        Map<String, Integer> issued = state.orThrow();
        if (!LORE.contains(serial)) {
            throw new IllegalArgumentException(serial + " is kept for no wreck");
        }
        if (issued.putIfAbsent(CLAIMED + serial, 1) != null) {
            throw new IllegalStateException(serial + " is already held by a pod");
        }
        setDirty();
    }

    /** True once a pod holds {@code serial}, see {@link #claim}. Throws if the saved serials are unreadable. */
    public boolean isHeld(String serial) {
        return state.orThrow().containsKey(CLAIMED + serial);
    }

    private static String format(String prefix, int number) {
        return String.format("%s-%04d", prefix, number);
    }

    private Versioned<Map<String, Integer>> versioned() {
        return state.versioned(Map::copyOf);
    }
}
