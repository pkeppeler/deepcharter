package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Fuses the drill turns up (#2207): a building's fuse comes out of the first rock a pod bores in the zone it lies in,
 * into the pilot's pack. Once per world, so there is nothing to search for and nothing to farm; a lost one is bought at
 * the upgrade terminal. It is no worldgen, so it is there in a world whose chunks were drawn before the building. It
 * saves which fuses have turned up; data of another version loads as unreadable and then turns up nothing.
 */
public final class FuseFinds extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fuse_finds");
    /** How far under the top of the zone the first fuse rock lies, so it is not found in the act of breaching. */
    static final int BELOW_TOP = 8;

    /** A layer (from 1) and its zone (0 at the top). */
    public record Where(int layer, int zone) {}

    private record Body(List<String> found) {
        private static final MapCodec<Body> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                        Codec.STRING.listOf().fieldOf("found").forGetter(Body::found))
                .apply(instance, Body::new));

        private Body {
            found = List.copyOf(found);
        }
    }

    private static final Codec<Versioned<Body>> VERSIONED_CODEC = Versioned.codec(VERSION, Body.CODEC, Map.of());

    /** The codec of the saved data, which never fails to decode. */
    public static final Codec<FuseFinds> CODEC = VERSIONED_CODEC.xmap(FuseFinds::new, FuseFinds::versioned);

    public static final SavedDataType<FuseFinds> TYPE =
            new SavedDataType<>(ID, FuseFinds::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final SavedState<Body> state;

    public FuseFinds() {
        this.state = SavedState.fresh(ID, VERSION, new Body(List.of()));
    }

    private FuseFinds(Versioned<Body> loaded) {
        this.state = SavedState.load(ID, VERSION, loaded, body -> body);
    }

    public static FuseFinds get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private Versioned<Body> versioned() {
        return state.versioned(body -> body);
    }

    /** Records that {@code building}'s fuse has turned up. False, changing nothing, when it had or cannot be saved. */
    public boolean turnUp(Building building) {
        if (!state.isReadable() || state.orThrow().found().contains(building.id())) {
            return false;
        }
        List<String> found = new ArrayList<>(state.orThrow().found());
        found.add(building.id());
        state.set(new Body(found));
        setDirty();
        return true;
    }

    /** Where the drill turns up {@code building}'s fuse, or empty for one found another way. */
    public static Optional<Where> where(Building building) {
        return switch (building) {
            case PERSONNEL_OFFICE -> Optional.of(new Where(2, 0));
            case PAY_OFFICE -> Optional.empty();
        };
    }

    static void init() {
        PodEvents.BORED.register(FuseFinds::onBored);
    }

    private static void onBored(PodEntity pod) {
        if (pod.getControllingPassenger() instanceof ServerPlayer pilot) {
            bored(pilot, pod.level(), pod.blockPosition().getY());
        }
    }

    /** {@code pilot}'s drill has broken rock with the pod at height {@code y} of {@code level}. */
    // test-seam: FuseFindsTest drills without boring a shaft, on finds and buildings of its own
    public static void bored(ServerPlayer pilot, Level level, int y) {
        Zones.of(level, y).ifPresent(zone -> {
            // The point BELOW_TOP over the pod is in the same zone only once the pod is that far into it.
            boolean deepEnough = Zones.of(level, y + BELOW_TOP).equals(Optional.of(zone));
            for (Building building : Building.values()) {
                if (deepEnough && where(building).equals(Optional.of(new Where(zone.layer(), zone.index())))) {
                    give(pilot, building);
                }
            }
        });
    }

    private static void give(ServerPlayer pilot, Building building) {
        MinecraftServer server = pilot.level().getServer();
        if (!Buildings.isReadable(server)
                || Buildings.isAwake(server, building)
                || !get(server).turnUp(building)) {
            return;
        }
        ItemStack fuse = new ItemStack(building.fuse());
        if (!pilot.getInventory().add(fuse)) {
            pilot.spawnAtLocation(pilot.level(), fuse);
        }
        pilot.sendSystemMessage(Component.translatable("message.deepcharter.building." + building.id() + ".found"));
    }
}
