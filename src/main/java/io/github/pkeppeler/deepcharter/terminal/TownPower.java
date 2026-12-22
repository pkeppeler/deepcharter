package io.github.pkeppeler.deepcharter.terminal;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Whether the town has power, for the whole world: the fuse goes into the west gate's breaker once, and every charter
 * uses what it powers (SPEC section 3, ADR 0204). It only changes and saves state; {@link Terminals} adds the player
 * and the events, and {@code colony/TownLights} draws it.
 *
 * <p>The saved file keeps the id of the repair state it replaced ({@code terminals}). Version 1 of it listed the parts
 * inserted in each terminal: a world with any terminal repaired (every one of its parts in) loads with the power on,
 * already fully lit. Data of another version loads as unreadable, is written back unchanged, and every use of it
 * throws, as for {@code CharterData} (ADR 0007).
 */
public final class TownPower extends SavedData {
    public static final int VERSION = 2;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "terminals");

    /**
     * The saved body.
     *
     * @param since the game time the fuse went in, from which the town lights outward; empty when the power is off, and
     *     for a town that loaded as powered from version 1, which is lit all at once
     */
    private record Body(boolean powered, Optional<Long> since, Optional<Boolean> migrated) {
        private static final Body OFF = new Body(false, Optional.empty(), Optional.empty());

        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.BOOL.fieldOf("powered").forGetter(Body::powered),
                        Codec.LONG.optionalFieldOf("since").forGetter(Body::since))
                .apply(instance, (powered, since) -> new Body(powered, since, Optional.empty())));
    }

    /**
     * The parts that repaired each terminal under version 1, by terminal: all of one set in means that one was
     * repaired.
     */
    private static final Map<String, Set<String>> OLD_REPAIRS = Map.of(
            "fuel_pump", Set.of("pump_motor", "fuel_valve"),
            "ore_processor", Set.of("smelter_coil", "crusher_gear", "ore_feeder"),
            "upgrade_terminal", Set.of("upgrade_board", "socket_array"),
            "repair_station", Set.of("welding_arm", "servo_unit", "repair_circuit"),
            "hangar_console", Set.of("drill_head", "fuel_injector", "rotor_hub", "tread_assembly"));

    private record OldEntry(Identifier type, List<Identifier> parts) {
        private static final Codec<OldEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Identifier.CODEC.fieldOf("type").forGetter(OldEntry::type),
                        Identifier.CODEC.listOf().fieldOf("parts").forGetter(OldEntry::parts))
                .apply(instance, OldEntry::new));

        private boolean repaired() {
            Set<String> needed = OLD_REPAIRS.get(type.getPath());
            return needed != null
                    && type.getNamespace().equals(DeepCharter.MOD_ID)
                    && needed.stream()
                            .allMatch(
                                    part -> parts.contains(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, part)));
        }
    }

    private static final MapCodec<Body> V1 =
            OldEntry.CODEC.listOf().fieldOf("terminals").xmap(TownPower::fromRepairs, body -> List.of());

    /** A world where nothing was ever put into a terminal has nothing to be told about. */
    private static Body fromRepairs(List<OldEntry> entries) {
        boolean powered = entries.stream().anyMatch(OldEntry::repaired);
        boolean used = entries.stream().anyMatch(entry -> !entry.parts().isEmpty());
        return new Body(powered, Optional.empty(), used ? Optional.of(powered) : Optional.empty());
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC, Map.of(1, V1));

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<TownPower> CODEC = VERSIONED_CODEC.xmap(TownPower::new, TownPower::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<TownPower> TYPE =
            new SavedDataType<>(ID, TownPower::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Body> state;

    public TownPower() {
        this.state = SavedState.fresh(ID, VERSION, Body.OFF);
    }

    private TownPower(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> body);
        // Saved in the new form at once, so the notice of the change is given in one server run only.
        // Asked of what loaded, not of the state: asking the state logs unreadable data, and its first use does that.
        if (loaded instanceof Versioned.Readable<Body>(Body body)
                && body.migrated().isPresent()) {
            setDirty();
        }
    }

    /**
     * Set when this server run loaded the data from version 1 with parts in a terminal: whether that left the power on.
     * Empty once a fuse has since gone into a world it left dark. Not saved.
     */
    public Optional<Boolean> migratedPowered() {
        return state.orThrow()
                .migrated()
                .filter(powered -> powered == state.orThrow().powered());
    }

    /** The world's power. Call on the server thread. */
    public static TownPower get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private Versioned<Body> versioned() {
        return state.versioned(body -> body);
    }

    /**
     * False (logged once) when the saved data is of a version this build cannot read. Gameplay code asks this and
     * refuses, instead of calling what throws.
     */
    public boolean isReadable() {
        return state.isReadable();
    }

    /** True once the fuse is in. */
    public boolean powered() {
        return state.orThrow().powered();
    }

    /** When the fuse went in, or empty when the power is off or the whole town is lit already. */
    public Optional<Long> since() {
        return state.orThrow().since();
    }

    /** Turns the power on at game time {@code now}. False, changing nothing, when it is on already. */
    boolean switchOn(long now) {
        if (powered()) {
            return false;
        }
        state.set(new Body(true, Optional.of(now), state.orThrow().migrated()));
        setDirty();
        return true;
    }
}
