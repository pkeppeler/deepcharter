package io.github.pkeppeler.deepcharter.wreck;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.Serials;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * The Hauler at the head of Convoy Nine (#2550, ADR 0279), a {@link LastingWreck}.
 *
 * <p>The first is HAULER-0009 ({@link Serials#FAMOUS_HAULER}), and so is each one set once it is lost, until that
 * number is registered. The first may come in sight of a crew; a later one never does.
 */
public final class ConvoyWreck {
    private static final LastingWreck HEAD = new Head();

    private ConvoyWreck() {}

    static void init() {
        HEAD.init();
    }

    /** Whether the charter of {@code player} has had its Hauler. False for a player on none, and while unreadable. */
    public static boolean hasHadItsHauler(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        return Charters.readableCharterOf(server, player.getUUID())
                .filter(charter -> hasHadItsHauler(server, charter.id()))
                .isPresent();
    }

    /** Whether {@code charter} has had its Hauler: it may restore no second one that it finds. */
    public static boolean hasHadItsHauler(MinecraftServer server, CharterId charter) {
        return HEAD.hasHad(server, charter);
    }

    /** {@link LastingWreck#awaited} for a Hauler. */
    static Optional<BlockPos> awaited(ServerLevel level, Optional<CharterId> charter, BlockPos from, int range) {
        return HEAD.awaited(level, charter, from, range);
    }

    private static final class Head extends LastingWreck {
        Head() {
            super(
                    Chassis.HAULER,
                    "the head of Convoy Nine",
                    "message.deepcharter.convoy.built_on",
                    Blocks.WATER.defaultBlockState());
        }

        @Override
        Optional<ConvoyData> data(MinecraftServer server) {
            return ConvoyData.readable(server);
        }

        @Override
        Optional<Zones.Span> zone(ServerLevel level) {
            return ConvoyNine.band(level).map(band -> Zones.span(band, ConvoyNine.ROAD_ZONE));
        }

        @Override
        Optional<BlockPos> foot(ServerLevel level, Zones.Span road) {
            return Optional.of(ConvoyNine.head(level, road.low() + WreckTuning.DEFAULT.convoyFloor()));
        }

        @Override
        Footing footing(ServerLevel level, Zones.Span road, BlockPos foot) {
            return new Footing(new Zones.Span(road.low() + 1, road.high() - Chassis.HAULER.boreHeight()), foot.getY());
        }

        @Override
        boolean mayComeInSight(ServerLevel level, FindData data) {
            return data.set(level.dimension()).isEmpty();
        }

        @Override
        void prepare(ServerLevel level, FindData data, PodEntity pod) {
            pod.setYRot(ConvoyNine.line(level).head().facing().toYRot());
            // One wreck at a time has the number: a second could never be restored once the first is.
            if (!Serials.get(level.getServer()).isHeld(Serials.FAMOUS_HAULER)
                    && data.famous().flatMap(id -> lies(level, id)).isEmpty()) {
                PodComponents.markLore(pod, Serials.FAMOUS_HAULER);
                pod.setCustomName(Component.literal(Serials.FAMOUS_HAULER));
            }
        }

        @Override
        void placed(FindData data, PodEntity pod) {
            if (PodComponents.loreSerial(pod).isPresent()) {
                data.setFamous(pod.getUUID());
            }
        }

        @Override
        void besides(ServerLevel level, BlockPos foot, List<ServerPlayer> players) {
            Vec3 head = Vec3.atLowerCornerOf(foot);
            if (players.stream()
                    .anyMatch(player -> player.position().closerThan(head, WreckTuning.DEFAULT.convoyHymnNear()))) {
                ConvoyHymn.sing(level, foot);
            }
            ConvoyGround.mendNode(level, players);
        }
    }
}
