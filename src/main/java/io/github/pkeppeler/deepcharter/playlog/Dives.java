package io.github.pkeppeler.deepcharter.playlog;

import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * The dives. One starts when a survival player pilots a pod, other than a tug, outside the colony and every outpost. It
 * is that pilot's: a pilot has one at a time, others aboard are its crew, and a second pilot of the same pod starts
 * none. It comes home when the pod is in the colony or an outpost. With an empty hold it ends there; with a haul it
 * ends when the haul goes, or as kept when it goes out again. A wreck ends it, and so does its pilot diving in another
 * pod. One that never comes home waits in {@link PlayLogData}, through logoffs and restarts. A dive that never reached
 * a layer is not written.
 *
 * <p>Each ore is counted once: a dive gives what its hold gained since it left. Money is counted once: only a sale or
 * a work order that empties the hold gives any, and a sale gives all that sold, with what earlier dives had left
 * aboard told apart.
 */
final class Dives {
    private Dives() {}

    static void start(MinecraftServer server, PlayLogData.State state, ServerPlayer player) {
        if (!(player.getVehicle() instanceof PodEntity pod)
                || pod.getControllingPassenger() != player
                || !player.gameMode.isSurvival()
                || pod.chassis().isTug()
                || Wrecks.isWreck(pod)
                || PlayLog.home(server, pod)) {
            return;
        }
        if (of(state, pod).isPresent()) {
            return;
        }
        PlayLogData.Dive held = state.dives.get(player.getUUID());
        if (held != null) {
            PlayLogData.Result result = held.arrived() ? PlayLogData.Result.KEPT : PlayLogData.Result.LEFT_POD;
            end(server, state, held, result, 0, 0);
        }
        // What moved in town is told before this dive's own.
        Holds.write(server, state, pod.getUUID());
        long now = PlayLog.playTime(player);
        PlayLogData.Hold aboard = hold(pod, PlayLogData.Hold.NOTHING);
        PlayLogData.Dive dive = new PlayLogData.Dive(
                player.getUUID(),
                pod.getUUID(),
                List.of(),
                now,
                now,
                0,
                false,
                Optional.empty(),
                false,
                build(pod),
                new PlayLogData.Reach(0, "", 0),
                aboard,
                aboard,
                new PlayLogData.Burn(0, FuelPump.litres(pod), pod.stranded()),
                Map.of(),
                Map.of());
        keep(server, state, dive);
        look(server, state, dive);
    }

    /** Looks at one dive still out: its pilot's clock always, and its pod where it can be found. */
    static void look(MinecraftServer server, PlayLogData.State state, PlayLogData.Dive dive) {
        Optional<PodEntity> found = PlayLog.find(server, dive.pod());
        if (dive.arrived()) {
            if (found.isEmpty() || Wrecks.isWreck(found.get())) {
                return;
            }
            PodEntity pod = found.get();
            if (!PlayLog.home(server, pod)) {
                end(server, state, dive, PlayLogData.Result.KEPT, 0, 0);
            } else if (empty(pod)) {
                end(server, state, dive, PlayLogData.Result.DUMPED, 0, 0);
            }
            return;
        }
        PlayLogData.Dive now = timed(server, dive, found.orElse(null));
        keep(server, state, now);
        if (found.isEmpty() || Wrecks.isWreck(found.get())) {
            return;
        }
        PodEntity pod = found.get();
        List<UUID> crew = new ArrayList<>(now.crew());
        for (Entity passenger : pod.getPassengers()) {
            if (passenger instanceof ServerPlayer aboard
                    && !aboard.getUUID().equals(now.pilot())
                    && !crew.contains(aboard.getUUID())) {
                crew.add(aboard.getUUID());
            }
        }
        float inTank = FuelPump.litres(pod);
        PlayLogData.Burn burn = new PlayLogData.Burn(
                now.burn().litres() + Math.max(0, now.burn().inTank() - inTank),
                inTank,
                now.burn().stranded() || pod.stranded());
        PlayLogData.Reach reach = deeper(now.reach(), pod);
        PlayLogData.Dive seen = now.looked(crew, build(pod), reach, hold(pod, now.hold()), burn);
        keep(server, state, seen);
        reachedALayer(server, state, now, seen);
        if (PlayLog.home(server, pod)) {
            arrive(server, state, seen, pod.fuel());
        }
    }

    /** {@code dive} with its pilot's clock moved on, when they are online. */
    private static PlayLogData.Dive timed(MinecraftServer server, PlayLogData.Dive dive, @Nullable PodEntity pod) {
        ServerPlayer pilot = server.getPlayerList().getPlayer(dive.pilot());
        if (pilot == null) {
            return dive;
        }
        return dive.at(PlayLog.playTime(pilot), !dive.arrived() && pod != null && pilot.getVehicle() == pod);
    }

    /** A pilot's first look at a layer is when they are down again. */
    private static void reachedALayer(
            MinecraftServer server, PlayLogData.State state, PlayLogData.Dive was, PlayLogData.Dive now) {
        if (was.reach().layer() == 0 && now.reach().layer() > 0) {
            Losses.wayBack(server, state, now);
        }
    }

    private static void keep(MinecraftServer server, PlayLogData.State state, PlayLogData.Dive dive) {
        state.dives.put(dive.pilot(), dive);
        PlayLogData.get(server).changed();
    }

    /** {@code dive} as it is once home: one that has arrived already keeps why it came. */
    private static PlayLogData.Dive cameHome(PlayLogData.Dive dive, float fuel) {
        if (dive.arrived()) {
            return dive;
        }
        PlayLogData.Ended why;
        if (dive.teleported()) {
            why = PlayLogData.Ended.TELEPORTED;
        } else if (dive.burn().stranded() || PodFuel.isLow(fuel)) {
            why = PlayLogData.Ended.FUEL;
        } else if (dive.hold().full()) {
            why = PlayLogData.Ended.FULL_HOLD;
        } else if (dive.hold().heavy()) {
            why = PlayLogData.Ended.WEIGHT;
        } else {
            why = PlayLogData.Ended.TURNED_BACK;
        }
        return dive.cameHome(why);
    }

    private static void arrive(MinecraftServer server, PlayLogData.State state, PlayLogData.Dive dive, float fuel) {
        PlayLogData.Dive home = cameHome(dive, fuel);
        keep(server, state, home);
        if (home.hold().count() == 0) {
            end(server, state, home, PlayLogData.Result.NOTHING, 0, 0);
        }
    }

    /** What one sale gives its dive's line. */
    private record Sale(long dollars, long carried) {}

    /** The sales now being paid, by pilot: from before the holds are emptied until after. */
    private static final Map<UUID, Sale> SELLING = new HashMap<>();

    /** The hold of each of {@code pods} is being sold: works out what each one's dive is given for it. */
    static void selling(MinecraftServer server, List<PodEntity> pods) {
        SELLING.clear();
        PlayLog.state(server).ifPresent(state -> {
            for (PodEntity pod : pods) {
                of(state, pod).filter(dive -> !dive.arrived()).ifPresent(dive -> look(server, state, dive));
                of(state, pod).ifPresent(dive -> {
                    PlayLogData.Dive home = cameHome(dive, pod.fuel());
                    PlayLogData.Hold sold = hold(pod, home.hold());
                    boolean atDepth = OutpostRates.atDepth(pod.level(), pod.getBlockY());
                    long dollars = sold.dollars(atDepth);
                    if (dollars > 0) {
                        long carried = Math.min(home.before().dollars(atDepth), dollars);
                        keep(server, state, home);
                        SELLING.put(home.pilot(), new Sale(dollars, carried));
                    }
                });
            }
        });
    }

    /**
     * Ore has been taken from {@code pods}: ends the dive of each that was sold, and that of each whose hold this
     * emptied at home, with where the ore went.
     */
    static void taken(MinecraftServer server, List<PodEntity> pods, HoldReason why, long paid) {
        PlayLog.state(server).ifPresent(state -> {
            long left = paid;
            for (PodEntity pod : pods) {
                Optional<PlayLogData.Dive> dive = of(state, pod);
                if (dive.isEmpty()) {
                    continue;
                }
                Sale sale = SELLING.remove(dive.get().pilot());
                if (why == HoldReason.SOLD) {
                    if (sale != null) {
                        end(server, state, dive.get(), PlayLogData.Result.SALE, sale.dollars(), sale.carried());
                    }
                    continue;
                }
                if (!empty(pod) || !PlayLog.home(server, pod)) {
                    continue;
                }
                PlayLogData.Result result =
                        why == HoldReason.ORDERED ? PlayLogData.Result.ORDER : PlayLogData.Result.WITHDRAWN;
                end(server, state, cameHome(dive.get(), pod.fuel()), result, left, 0);
                left = 0;
            }
        });
    }

    static void teleported(MinecraftServer server, PodEntity pod) {
        PlayLog.state(server)
                .ifPresent(state -> of(state, pod)
                        .filter(dive -> !dive.arrived())
                        .ifPresent(dive -> keep(server, state, dive.tookTheTeleporter())));
    }

    static void hullLost(PodEntity pod, HullCause cause, float amount) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        PlayLog.state(level.getServer())
                .ifPresent(state -> of(state, pod)
                        .filter(dive -> !dive.arrived())
                        .ifPresent(dive -> {
                            Map<HullCause, Float> hull = new HashMap<>(dive.hull());
                            hull.merge(cause, amount, Float::sum);
                            keep(level.getServer(), state, dive.losing(hull));
                        }));
    }

    /** {@code pod}'s drill has met a beat of layer 7: it was jarred, or its pilot let go in time. */
    static void beatMet(PodEntity pod, boolean jarred) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        PlayLog.state(level.getServer())
                .ifPresent(state -> of(state, pod)
                        .filter(dive -> !dive.arrived())
                        .ifPresent(dive -> keep(level.getServer(), state, dive.met(jarred))));
    }

    /** {@code pod} is lost: ends its dive, on its own pilot's clock whoever had the controls. */
    static void wrecked(MinecraftServer server, PlayLogData.State state, PodEntity pod) {
        of(state, pod).ifPresent(open -> {
            PlayLogData.Dive timed = timed(server, open, pod);
            PlayLogData.Reach reach = deeper(timed.reach(), pod);
            PlayLogData.Dive last =
                    timed.looked(timed.crew(), timed.build(), reach, hold(pod, timed.hold()), timed.burn());
            reachedALayer(server, state, open, last);
            end(server, state, last.cameHome(PlayLogData.Ended.WRECK), PlayLogData.Result.WRECK, 0, 0);
        });
    }

    static Optional<PlayLogData.Dive> of(PlayLogData.State state, PodEntity pod) {
        return state.dives.values().stream()
                .filter(dive -> dive.pod().equals(pod.getUUID()))
                .findFirst();
    }

    private static void end(
            MinecraftServer server,
            PlayLogData.State state,
            PlayLogData.Dive dive,
            PlayLogData.Result result,
            long dollars,
            long carried) {
        state.dives.remove(dive.pilot());
        PlayLogData.get(server).changed();
        if (dive.reach().layer() == 0) {
            return;
        }
        Holds.Moves moves = Holds.take(server, state, dive.pod());
        Map<String, Double> hull = new TreeMap<>();
        dive.hull().forEach((cause, amount) -> hull.put(PlayLogData.word(cause), PlayLog.tenths(amount)));
        Map<String, Integer> ores = new TreeMap<>();
        dive.hold().ores().forEach((ore, held) -> {
            int gained = held - dive.before().ores().getOrDefault(ore, 0);
            if (gained > 0) {
                ores.put(ore, gained);
            }
        });
        List<Integer> crew = dive.crew().stream()
                .map(member -> PlayLog.number(server, state, member))
                .toList();
        Line line = new Line.Dive(
                PlayLog.number(server, state, dive.pilot()),
                crew,
                PlayLog.minutesOf(dive.seen()),
                PlayLog.minutesOf(dive.start()),
                dive.aboard() / 20,
                dive.build().chassis(),
                dive.build().parts(),
                dive.reach().layer(),
                dive.reach().zone(),
                dive.reach().depth(),
                PlayLog.tenths(dive.burn().litres()),
                hull,
                dive.beats(),
                ores,
                dollars,
                carried,
                moves.in(),
                moves.out(),
                dive.ended().map(PlayLogData::word),
                PlayLogData.word(result));
        PlayLog.write(line);
        if (result != PlayLogData.Result.WRECK && result != PlayLogData.Result.LEFT_POD) {
            cameHomeToAll(server, state, dive);
        }
    }

    /** A dive home is the last thing for its pilot, and for each of its crew who is still on. */
    private static void cameHomeToAll(MinecraftServer server, PlayLogData.State state, PlayLogData.Dive dive) {
        Sessions.did(server, state, dive.pilot(), PlayLogData.Thing.DIVE, dive.seen());
        for (UUID member : dive.crew()) {
            ServerPlayer player = server.getPlayerList().getPlayer(member);
            if (player != null) {
                Sessions.did(server, state, member, PlayLogData.Thing.DIVE, PlayLog.playTime(player));
            }
        }
    }

    static PlayLogData.Build build(PodEntity pod) {
        Map<String, Integer> parts = new HashMap<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            int tier = PodComponents.effectiveTier(pod, track);
            if (tier > 0) {
                parts.put(track.id(), tier);
            }
        }
        return new PlayLogData.Build(pod.chassis().id(), parts);
    }

    /** {@code reach}, or where {@code entity} is when that is deeper. */
    static PlayLogData.Reach deeper(PlayLogData.Reach reach, Entity entity) {
        Optional<LayerChain.Band> band = LayerChain.layerAt(entity.level(), entity.getBlockY());
        int depth = Depth.of(entity.level(), entity.getBlockY());
        if (band.isEmpty() || (reach.layer() > 0 && depth <= reach.depth())) {
            return reach;
        }
        return new PlayLogData.Reach(band.get().layer(), PlayLog.zone(entity), depth);
    }

    private static boolean empty(PodEntity pod) {
        PodCargo cargo = pod.cargo();
        return cargo.isReadable() && cargo.entries().isEmpty() && cargo.finds().isEmpty();
    }

    /** The hold as it is, or {@code otherwise} when this build cannot read it. */
    static PlayLogData.Hold hold(PodEntity pod, PlayLogData.Hold otherwise) {
        PodCargo cargo = pod.cargo();
        if (!cargo.isReadable()) {
            return otherwise;
        }
        long colony = 0;
        long outpost = 0;
        for (PodCargo.Entry entry : cargo.entries()) {
            Optional<OreType> ore = OreRegistry.typeOf(entry.stack());
            if (ore.isPresent()) {
                int count = entry.stack().getCount();
                colony += OutpostRates.colonyOrePrice(ore.get()) * count;
                outpost += OutpostRates.outpostOrePrice(ore.get()) * count;
            }
        }
        for (ItemStack find : cargo.finds()) {
            var kind = FindRegistry.findOf(find).orElseThrow().kind();
            colony += OutpostRates.colonyFindPrice(kind) * find.getCount();
            outpost += OutpostRates.outpostFindPrice(kind) * find.getCount();
        }
        return new PlayLogData.Hold(
                cargo.wares(),
                colony,
                outpost,
                cargo.occupied() >= PodStats.of(pod).cargoSlots(),
                PodLoad.of(pod).cannotClimb());
    }
}
