package io.github.pkeppeler.deepcharter.playlog;

import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The losses and the way back. A loss is written at once, and again when its pilot is next down, with what became of
 * the pod. A loss whose pilot's clock is not known, as with a wreck nobody was flying whose owner is away, is not
 * written at all.
 */
final class Losses {
    private Losses() {}

    /** A pod is a wreck, or a tug is lost: ends its dive and writes the loss. */
    static void lost(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        MinecraftServer server = level.getServer();
        PlayLog.state(server).ifPresent(state -> {
            Optional<UUID> owner = HangarData.readable(server)
                    .flatMap(data -> data.slotHolding(pod.getUUID()))
                    .map(HangarData.Slot::player);
            Optional<PlayLogData.Dive> dive = Dives.of(state, pod);
            Optional<UUID> rider = pod.getControllingPassenger() instanceof ServerPlayer player
                    ? Optional.of(player.getUUID())
                    : Optional.empty();
            Optional<UUID> whose =
                    rider.or(() -> dive.map(PlayLogData.Dive::pilot)).or(() -> owner);
            PlayLogData.Hold hold =
                    Dives.hold(pod, dive.map(PlayLogData.Dive::hold).orElse(PlayLogData.Hold.NOTHING));
            Dives.wrecked(server, state, pod);
            if (whose.isEmpty()) {
                return;
            }
            UUID pilot = whose.get();
            ServerPlayer online = server.getPlayerList().getPlayer(pilot);
            if (online != null && !online.gameMode.isSurvival()) {
                return;
            }
            // Online, their own clock; away, the last moment their dive saw them, when it was their dive.
            Optional<Long> clock = online != null
                    ? Optional.of(PlayLog.playTime(online))
                    : dive.filter(open -> open.pilot().equals(pilot)).map(PlayLogData.Dive::seen);
            if (clock.isEmpty()) {
                return;
            }
            long now = clock.get();
            boolean atHome = PlayLog.home(server, pod);
            int layer = LayerChain.layerAt(pod.level(), pod.getBlockY())
                    .map(LayerChain.Band::layer)
                    .orElse(0);
            String zone = PlayLog.zone(pod);
            PlayLogData.Build build = Dives.build(pod);
            Line line = new Line.Loss(
                    PlayLog.number(server, state, pilot),
                    PlayLog.minutesOf(now),
                    build.chassis(),
                    build.parts(),
                    layer,
                    zone,
                    Math.max(0, Depth.of(pod.level(), pod.getBlockY())),
                    atHome,
                    hold.colonyDollars());
            PlayLog.write(line);
            Sessions.did(server, state, pilot, PlayLogData.Thing.LOSS, now);
            keep(
                    server,
                    state,
                    new PlayLogData.Loss(
                            pod.getUUID(),
                            pilot,
                            owner,
                            now,
                            pod.chassis().id(),
                            layer,
                            zone,
                            atHome,
                            Optional.empty(),
                            0));
        });
    }

    private static void keep(MinecraftServer server, PlayLogData.State state, PlayLogData.Loss loss) {
        state.losses.put(loss.pod(), loss);
        PlayLogData.get(server).changed();
    }

    /** Records that a wreck has been brought home, which is seen now or not at all: its chunk may unload again. */
    static void towedHome(MinecraftServer server, PlayLogData.State state, PlayLogData.Loss loss) {
        if (loss.atHome() || loss.outcome().isPresent()) {
            return;
        }
        PlayLog.find(server, loss.pod())
                .filter(pod -> Wrecks.isWreck(pod) && PlayLog.home(server, pod))
                .ifPresent(pod -> {
                    Pods.became(pod, PodReason.TOWED_HOME);
                    keep(server, state, loss.became(PlayLogData.Outcome.TOWED_HOME, 0));
                });
    }

    /** The pilot of {@code dive} is down again: says what became of each pod they lost before it. */
    static void wayBack(MinecraftServer server, PlayLogData.State state, PlayLogData.Dive dive) {
        for (PlayLogData.Loss loss : List.copyOf(state.losses.values())) {
            if (!loss.pilot().equals(dive.pilot()) || loss.at() > dive.start()) {
                continue;
            }
            Line line = new Line.Back(
                    PlayLog.number(server, state, loss.pilot()),
                    PlayLog.minutesOf(dive.start()),
                    loss.chassis(),
                    loss.layer(),
                    loss.zone(),
                    loss.atHome(),
                    PlayLogData.word(loss.outcome().orElse(PlayLogData.Outcome.LEFT)),
                    loss.cost(),
                    PlayLog.minutesOf(dive.start() - loss.at()));
            PlayLog.write(line);
            state.losses.remove(loss.pod());
            PlayLogData.get(server).changed();
        }
    }

    static void recovered(MinecraftServer server, UUID pod, PlayLogData.Outcome outcome, long dollars) {
        PlayLog.state(server).ifPresent(state -> {
            PlayLogData.Loss loss = state.losses.get(pod);
            if (loss != null) {
                keep(server, state, loss.became(outcome, dollars));
            }
        });
    }

    /** A pod was taken out of the world: a lost one that nothing has recovered, and nobody towed home, is given up. */
    static void scrapped(MinecraftServer server, UUID pod) {
        PlayLog.state(server).ifPresent(state -> {
            PlayLogData.Loss loss = state.losses.get(pod);
            // A tug's loss takes it out of the world at once, which gives nothing up.
            if (loss != null && loss.outcome().isEmpty() && !loss.chassis().equals(Chassis.TUG.id())) {
                recovered(server, pod, PlayLogData.Outcome.GIVEN_UP, 0);
            }
        });
    }

    /** {@code player} wrote their Mole off: its wreck may not be loaded, so it is found by who held it. */
    static void writtenOff(MinecraftServer server, UUID player) {
        PlayLog.state(server).ifPresent(state -> {
            for (PlayLogData.Loss loss : List.copyOf(state.losses.values())) {
                if (unpaid(loss)
                        && loss.owner().filter(player::equals).isPresent()
                        && loss.chassis().equals(Chassis.MOLE.id())) {
                    recovered(server, loss.pod(), PlayLogData.Outcome.GIVEN_UP, HangarTuning.DEFAULT.writeOffCost());
                }
            }
        });
    }

    /** Neither restored nor given up at a price: what a scrap or a write-off can still end. */
    private static boolean unpaid(PlayLogData.Loss loss) {
        return loss.outcome().filter(PlayLogData.Outcome.RESTORED::equals).isEmpty() && loss.cost() == 0;
    }
}
