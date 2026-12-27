package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** A place in the real Basin for the Undertow's evidence (#922): open water over a floor, and a crew's pod on it. */
public final class UndertowScene {
    private static final int FROM = 400;
    private static final int STEP = 12;
    private static final int LOOKS = 40;
    /** Rows of water a place needs over its floor, and blocks of it on each side. */
    private static final int ROOM = 18;

    private static final int CLEAR = 12;

    private UndertowScene() {}

    /** The first place along a line across the Basin with open water over it and round it. */
    public static Vec3 place(ServerLevel level) {
        for (int look = 0; look < LOOKS; look++) {
            BlockPos floor = floor(level, FROM + look * STEP, FROM);
            if (floor != null && isOpen(level, floor)) {
                return Vec3.atBottomCenterOf(floor);
            }
        }
        throw new AssertionError("no open water in the Basin along z " + FROM);
    }

    private static @Nullable BlockPos floor(ServerLevel level, int x, int z) {
        Zones.Span rows = Zones.span(TestLayers.band(level, Undertow.LAYER), Undertow.ZONE);
        for (int y = rows.high() - ROOM; y > rows.low(); y--) {
            BlockPos at = new BlockPos(x, y, z);
            if (isWater(level, at) && !isWater(level, at.below())) {
                return at;
            }
        }
        return null;
    }

    private static boolean isOpen(ServerLevel level, BlockPos floor) {
        for (int up = 0; up < ROOM; up++) {
            if (!isWater(level, floor.above(up))) {
                return false;
            }
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int off = 2; off <= CLEAR; off += 2) {
                    if (!isWater(level, floor.offset(dx * off, 4, dz * off))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean isWater(ServerLevel level, BlockPos at) {
        return level.getBlockState(at).is(Blocks.WATER);
    }

    /** Founds the crew's charter with {@code director}, unless they have one. */
    public static void found(MinecraftServer server, ServerPlayer director) {
        if (Charters.charterOfOrThrow(server, director.getUUID()).isEmpty()) {
            Charters.found(server, director.getUUID(), "Pell, Orrin and Dace");
        }
    }

    /** Signs {@code hand} on to the charter of {@code director}, so that they may board its pod. */
    public static void signOn(MinecraftServer server, ServerPlayer director, ServerPlayer hand) {
        CharterId charter = Charters.charterOfOrThrow(server, director.getUUID())
                .orElseThrow()
                .id();
        if (Charters.setOpen(server, director.getUUID(), true).isPresent()
                || Charters.signOn(server, hand.getUUID(), charter).isPresent()) {
            throw new AssertionError("the crewmate could not sign on");
        }
    }

    /** A crew's pod at {@code place}, with {@code parts} on it, {@code riders} aboard in that order. */
    // seats-pod: adds the pod and seats its riders
    public static PodEntity pod(
            ServerLevel level,
            EntityType<PodEntity> type,
            Vec3 place,
            Map<ComponentTrack, Integer> parts,
            ServerPlayer... riders) {
        ServerPlayer first = riders[0];
        found(level.getServer(), first);
        CharterId charter = Charters.charterOfOrThrow(level.getServer(), first.getUUID())
                .orElseThrow()
                .id();
        PodEntity pod = TestEntities.create(type, level);
        pod.setPos(place);
        pod.setYRot(0f);
        pod.setFuel(100f);
        level.addFreshEntity(pod);
        // SHORTCUT: the pod and its parts are set down, not bought.
        PodComponents.register(pod, charter);
        parts.forEach((track, tier) ->
                PodComponents.install(pod, ComponentItems.mint(level.getServer(), track, tier, charter)));
        pod.setHull(pod.maxHull());
        for (ServerPlayer rider : riders) {
            if (!rider.startRiding(pod)) {
                throw new AssertionError(rider.getName().getString() + " could not board the pod");
            }
        }
        return pod;
    }
}
