package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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
 * Which buildings are awake, for the whole world (ADR 0210). It only changes and saves state; {@link Buildings} adds
 * the player and the events. Data of another version loads as unreadable, is written back unchanged, and every use of
 * it throws, as for {@code TownPower}.
 *
 * <p>It also saves which buildings the world has heard of, so that a building added to the list later is judged once
 * for a world saved before it: {@link #meet}.
 */
public final class BuildingPower extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "buildings");

    /** A building that is awake, with the game time its fuse went in; no time when it loaded as awake, lit at once. */
    private record Awake(String building, Optional<Long> since) {
        private static final Codec<Awake> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        Codec.STRING.fieldOf("building").forGetter(Awake::building),
                        Codec.LONG.optionalFieldOf("since").forGetter(Awake::since))
                .apply(instance, Awake::new));
    }

    private record Body(List<Awake> awake, List<String> known) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Awake.CODEC.listOf().fieldOf("awake").forGetter(Body::awake),
                        Codec.STRING.listOf().fieldOf("known").forGetter(Body::known))
                .apply(instance, Body::new));

        private Body {
            awake = List.copyOf(awake);
            known = List.copyOf(known);
        }
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC, Map.of());

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<BuildingPower> CODEC = VERSIONED_CODEC.xmap(BuildingPower::new, BuildingPower::versioned);

    public static final SavedDataType<BuildingPower> TYPE =
            new SavedDataType<>(ID, BuildingPower::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Body> state;

    public BuildingPower() {
        this.state = SavedState.fresh(ID, VERSION, new Body(List.of(), List.of()));
    }

    private BuildingPower(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> body);
    }

    /** The world's buildings. Call on the server thread. */
    public static BuildingPower get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private Versioned<Body> versioned() {
        return state.versioned(body -> body);
    }

    /** False (logged once) when the saved data is of a version this build cannot read. */
    public boolean isReadable() {
        return state.isReadable();
    }

    public boolean awake(Building building) {
        return found(building).isPresent();
    }

    /** When its fuse went in, or empty when it is shut or loaded as awake. */
    public Optional<Long> since(Building building) {
        return found(building).flatMap(Awake::since);
    }

    private Optional<Awake> found(Building building) {
        return state.orThrow().awake().stream()
                .filter(one -> one.building().equals(building.id()))
                .findFirst();
    }

    /**
     * Meets every building this world has not heard of, once each: in a town that already has power, one whose trade
     * was open before it had a door ({@link Building#openBefore}) is awake. Run it when the server starts, before
     * anything can give the town power.
     */
    // test-seam: BuildingTest meets an old lit world and a new one on data of its own
    public void meet(boolean townPowered) {
        Body body = state.orThrow();
        Set<String> known = new HashSet<>(body.known());
        Map<String, Awake> awake = new HashMap<>();
        body.awake().forEach(one -> awake.put(one.building(), one));
        boolean changed = false;
        for (Building building : Building.values()) {
            if (known.add(building.id())) {
                changed = true;
                if (townPowered && building.openBefore()) {
                    awake.put(building.id(), new Awake(building.id(), Optional.empty()));
                }
            }
        }
        if (changed) {
            state.set(new Body(List.copyOf(awake.values()), List.copyOf(known)));
            setDirty();
        }
    }

    /** Wakes {@code building}, open and lit already, for a world that starts after its fuse went in (#2345). */
    public void wakeAtOnce(Building building) {
        wake(building, Optional.empty());
    }

    /** Wakes {@code building} at game time {@code now}. False, changing nothing, when it is awake already. */
    // test-seam: BuildingTest wakes a building on data of its own
    public boolean wake(Building building, long now) {
        return wake(building, Optional.of(now));
    }

    private boolean wake(Building building, Optional<Long> since) {
        if (awake(building)) {
            return false;
        }
        Body body = state.orThrow();
        List<Awake> awake = new ArrayList<>(body.awake());
        awake.add(new Awake(building.id(), since));
        state.set(new Body(awake, body.known()));
        setDirty();
        return true;
    }
}
