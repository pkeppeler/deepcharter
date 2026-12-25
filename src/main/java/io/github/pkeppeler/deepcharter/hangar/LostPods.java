package io.github.pkeppeler.deepcharter.hangar;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * The pods that crews have lost and not got back (#2419, ADR 0250), saved with the world: what each is and the depth
 * that prices it, so the hangar can give one up whose chunk is not loaded. A wreck that nobody owns is not in it.
 * {@link WriteOff} keeps it. Data of another version loads as unreadable and is written back unchanged.
 */
public final class LostPods extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lost_pods");

    private static final Codec<Chassis> CHASSIS = Codec.STRING.comapFlatMap(
            id -> Chassis.all().stream()
                    .filter(chassis -> chassis.id().equals(id))
                    .findFirst()
                    .map(DataResult::success)
                    .orElseGet(() -> DataResult.error(() -> "no chassis " + id)),
            Chassis::id);

    /**
     * One lost pod.
     *
     * @param serial empty for a Mole of an older world whose number is not on record
     * @param depth  metres under sea level of the deepest place it has lain since it was lost, never under 0. A tow up
     *               does not lower it
     * @param gone   it left the world some other way than through the hangar, so there is no wreck to tow
     */
    public record Lost(UUID pod, Chassis chassis, Optional<String> serial, int depth, boolean gone) {
        private static final Codec<Lost> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("pod").forGetter(Lost::pod),
                        CHASSIS.fieldOf("chassis").forGetter(Lost::chassis),
                        Codec.STRING.optionalFieldOf("serial").forGetter(Lost::serial),
                        Codec.INT.fieldOf("depth").forGetter(Lost::depth),
                        Codec.BOOL.fieldOf("gone").forGetter(Lost::gone))
                .apply(instance, Lost::new));
    }

    /** How deep {@code player}'s last Mole was lost, which prices the next one they buy. */
    private record LastMole(UUID player, int depth) {
        private static final Codec<LastMole> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("player").forGetter(LastMole::player),
                        Codec.INT.fieldOf("depth").forGetter(LastMole::depth))
                .apply(instance, LastMole::new));
    }

    /** Where the wreck {@code pod}, given up and not yet destroyed, was last seen. */
    private record Waiting(UUID pod, GlobalPos at) {
        private static final Codec<Waiting> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                        UUIDUtil.CODEC.fieldOf("pod").forGetter(Waiting::pod),
                        GlobalPos.CODEC.fieldOf("at").forGetter(Waiting::at))
                .apply(instance, Waiting::new));
    }

    private record Body(List<Lost> lost, List<LastMole> lastMoles, List<Waiting> waiting) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Lost.CODEC.listOf().fieldOf("lost").forGetter(Body::lost),
                        LastMole.CODEC.listOf().fieldOf("last_moles").forGetter(Body::lastMoles),
                        Waiting.CODEC.listOf().fieldOf("waiting").forGetter(Body::waiting))
                .apply(instance, Body::new));
    }

    private static final class Live {
        final Map<UUID, Lost> lost = new LinkedHashMap<>();
        final Map<UUID, Integer> lastMoles = new LinkedHashMap<>();
        final Map<UUID, GlobalPos> waiting = new LinkedHashMap<>();
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC);
    public static final Codec<LostPods> CODEC = VERSIONED_CODEC.xmap(LostPods::new, LostPods::versioned);
    // Datafixer type: as for CharterData (ADR 0007), vanilla's fixers find nothing of theirs in a file that carries our
    // own version.
    public static final SavedDataType<LostPods> TYPE =
            new SavedDataType<>(ID, LostPods::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Live> state;

    public LostPods() {
        this.state = SavedState.fresh(ID, VERSION, new Live());
    }

    private LostPods(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> {
            Live live = new Live();
            body.lost().forEach(lost -> live.lost.put(lost.pod(), lost));
            body.lastMoles().forEach(last -> live.lastMoles.put(last.player(), last.depth()));
            body.waiting().forEach(wreck -> live.waiting.put(wreck.pod(), wreck.at()));
            return live;
        });
    }

    private Versioned<Body> versioned() {
        return state.versioned(live -> new Body(
                new ArrayList<>(live.lost.values()),
                live.lastMoles.entrySet().stream()
                        .map(last -> new LastMole(last.getKey(), last.getValue()))
                        .toList(),
                live.waiting.entrySet().stream()
                        .map(wreck -> new Waiting(wreck.getKey(), wreck.getValue()))
                        .toList()));
    }

    /** The world's lost pods if they are readable; otherwise empty, after logging that once. Never throws. */
    static Optional<LostPods> readable(MinecraftServer server) {
        LostPods data = server.getDataStorage().computeIfAbsent(TYPE);
        return data.state.isReadable() ? Optional.of(data) : Optional.empty();
    }

    Optional<Lost> of(UUID pod) {
        return Optional.ofNullable(state.orThrow().lost.get(pod));
    }

    List<Lost> all() {
        return List.copyOf(state.orThrow().lost.values());
    }

    /** Records {@code now}, at the deeper of its depth and the one on record. */
    void put(Lost now) {
        Lost before = state.orThrow().lost.get(now.pod());
        int depth = Math.max(now.depth(), before == null ? 0 : before.depth());
        Lost deepest = new Lost(now.pod(), now.chassis(), now.serial(), depth, now.gone());
        if (!deepest.equals(before)) {
            state.orThrow().lost.put(now.pod(), deepest);
            setDirty();
        }
    }

    /** The pod is back, given up or scrapped. */
    void forget(UUID pod) {
        if (state.orThrow().lost.remove(pod) != null) {
            setDirty();
        }
    }

    /** Records where the given-up wreck {@code pod} lies, so that its chunk can be asked for until it is finished. */
    void waitAt(UUID pod, GlobalPos at) {
        if (!at.equals(state.orThrow().waiting.put(pod, at))) {
            setDirty();
        }
    }

    Optional<GlobalPos> waitsAt(UUID pod) {
        return Optional.ofNullable(state.orThrow().waiting.get(pod));
    }

    /** The given-up wreck {@code pod} is no more. */
    void finished(UUID pod) {
        if (state.orThrow().waiting.remove(pod) != null) {
            setDirty();
        }
    }

    /** How deep the last Mole of {@code player} was lost, 0 when they have lost none since their last new one. */
    int lastMole(UUID player) {
        return state.orThrow().lastMoles.getOrDefault(player, 0);
    }

    void setLastMole(UUID player, int depth) {
        state.orThrow().lastMoles.put(player, depth);
        setDirty();
    }

    void forgetLastMole(UUID player) {
        if (state.orThrow().lastMoles.remove(player) != null) {
            setDirty();
        }
    }
}
