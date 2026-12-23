package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.SavedState;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.layer.CaveCrateBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * The one way a building's fuse turns up in the dig (#2193): {@link #where} names each building's place, a zone of a
 * layer or a layer's deep crates. It is certain, not a chance, while the building is shut and its fuse has not turned
 * up. A pod's drill in the zone uncovers a fuse box in the wall of its bore (pod/FuseBox, #2206), and the fuse turns
 * up when it goes from the box to a pack. Rock dug there by hand, or a crate opened there, puts it in the finder's
 * pack, or at their feet. Once per world; after that the upgrade terminal sells a replacement. It is no worldgen, so
 * it works in a world whose chunks were drawn before the building. It saves which fuses have turned up; data of
 * another version loads as unreadable and then turns up none.
 */
public final class FuseFinds extends SavedData {
    public static final int VERSION = 1;
    private static final Identifier ID = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "fuse_finds");

    /** Where a fuse turns up. Layers count from 1. */
    public sealed interface Where {
        int layer();

        /** The drill turns it up in one zone of one layer, 0 at the top. */
        record Dig(int layer, int zone) implements Where {}

        /** A deep crate of one layer holds it. */
        record Crate(int layer) implements Where {}
    }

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

    /** Whether {@code building}'s fuse has turned up in this world. False when the save cannot be read. */
    public boolean turnedUp(Building building) {
        return state.isReadable() && state.orThrow().found().contains(building.id());
    }

    /** Records that {@code building}'s fuse has turned up. False, changing nothing, when it had or cannot be saved. */
    private boolean turnUp(Building building) {
        if (!state.isReadable() || turnedUp(building)) {
            return false;
        }
        List<String> found = new ArrayList<>(state.orThrow().found());
        found.add(building.id());
        state.set(new Body(found));
        setDirty();
        return true;
    }

    /** Takes {@code building} off the list of fuses that have turned up. */
    // test-seam: FuseBoxTest drills for a fuse that a test of an earlier batch may have turned up
    public void forget(Building building) {
        if (state.isReadable()) {
            List<String> found = new ArrayList<>(state.orThrow().found());
            found.remove(building.id());
            state.set(new Body(found));
            setDirty();
        }
    }

    /** Where {@code building}'s fuse turns up, or empty for one found another way. */
    public static Optional<Where> where(Building building) {
        return switch (building) {
            // Aboard the wreck of the first tow (#2204).
            case PAY_OFFICE -> Optional.empty();
            // The Deep Claim, where lava starts (#2206).
            case BRICKWORKS -> Optional.of(new Where.Dig(1, Zones.count(1) - 1));
            // The Upper Levels, the top of layer 2 (#2207).
            case PERSONNEL_OFFICE -> Optional.of(new Where.Dig(2, 0));
            case HOIST_HOUSE -> Optional.of(new Where.Crate(3));
        };
    }

    static void init() {
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
            if (!(player instanceof ServerPlayer finder) || finder.isCreative() || finder.isSpectator()) {
                return;
            }
            if (state.is(LayerBlocks.CAVE_CRATE)) {
                crateOpened(finder, state.getValue(CaveCrateBlock.LAYER), FuseFinds::where);
            } else if (state.is(HazardBlocks.NATURAL_ROCK)) {
                dug(finder, level, pos.getY(), FuseFinds::where);
            }
        });
    }

    /** {@code finder} has dug rock at height {@code y} of {@code level} by hand. */
    // test-seam: FuseFindsTest gives a building a place of its own
    public static void dug(ServerPlayer finder, Level level, int y, Function<Building, Optional<Where>> places) {
        Zones.of(level, y).ifPresent(zone -> turnUp(finder, new Where.Dig(zone.layer(), zone.index()), places));
    }

    /** {@code finder} has opened a deep crate of {@code layer}. */
    // test-seam: FuseFindsTest gives a building a place of its own
    public static void crateOpened(ServerPlayer finder, int layer, Function<Building, Optional<Where>> places) {
        turnUp(finder, new Where.Crate(layer), places);
    }

    private static void turnUp(ServerPlayer finder, Where here, Function<Building, Optional<Where>> places) {
        for (Building building : Building.values()) {
            if (places.apply(building).equals(Optional.of(here))) {
                give(finder, building);
            }
        }
    }

    /**
     * The building whose fuse a dig at {@code here} turns up now: its place, while it is shut and its fuse has not
     * turned up. Empty when there is none, or the saved data is unreadable.
     */
    public static Optional<Building> due(
            MinecraftServer server, Where here, Function<Building, Optional<Where>> places) {
        for (Building building : Building.values()) {
            if (places.apply(building).equals(Optional.of(here)) && isDue(server, building)) {
                return Optional.of(building);
            }
        }
        return Optional.empty();
    }

    /** True while {@code building} stands, is shut and its fuse has not turned up. */
    public static boolean isDue(MinecraftServer server, Building building) {
        FuseFinds finds = get(server);
        return Buildings.isReadable(server)
                && Buildings.stands(server, building)
                && !Buildings.isAwake(server, building)
                && finds.state.isReadable()
                && !finds.turnedUp(building);
    }

    /**
     * Puts {@code building}'s fuse, which {@link #isDue}, into {@code finder}'s pack and records that it has turned up,
     * with its sound and lines: the one hand-over of every find. False, changing nothing, when the pack has no room.
     */
    public static boolean collect(ServerPlayer finder, Building building) {
        if (!finder.getInventory().add(new ItemStack(building.fuse()))) {
            return false;
        }
        get(finder.level().getServer()).turnUp(building);
        announce(finder, building);
        return true;
    }

    private static void give(ServerPlayer finder, Building building) {
        MinecraftServer server = finder.level().getServer();
        if (!isDue(server, building)) {
            return;
        }
        get(server).turnUp(building);
        ItemStack fuse = new ItemStack(building.fuse());
        if (!finder.getInventory().add(fuse)) {
            finder.spawnAtLocation(finder.level(), fuse);
        }
        announce(finder, building);
    }

    private static void announce(ServerPlayer finder, Building building) {
        finder.level()
                .playSound(
                        null,
                        finder.getX(),
                        finder.getY(),
                        finder.getZ(),
                        DeepSound.FUSE_FIND.event(),
                        SoundSource.PLAYERS,
                        1.0F,
                        1.0F);
        finder.level()
                .getServer()
                .getPlayerList()
                .broadcastSystemMessage(
                        Component.translatable(
                                "message.deepcharter.fuse_find.has", finder.getDisplayName(), building.title()),
                        false);
        finder.sendSystemMessage(Component.translatable("message.deepcharter.building." + building.id() + ".found"));
    }
}
