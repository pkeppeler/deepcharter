package io.github.pkeppeler.deepcharter.playlog;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.MarketEvents;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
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
    private static final PlayLogData.Hold NOTHING_ABOARD = new PlayLogData.Hold(Map.of(), 0, 0, false, false);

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
        PlayLogData.Dive held = state.dives.get(player.getUUID());
        if (held != null && held.pod().equals(pod.getUUID())) {
            return;
        }
        if (state.dives.values().stream().anyMatch(other -> other.pod().equals(pod.getUUID()))) {
            return;
        }
        if (held != null) {
            PlayLogData.Result result = held.arrived() ? PlayLogData.Result.KEPT : PlayLogData.Result.LEFT_POD;
            end(server, state, held, result, 0, 0);
        }
        long now = PlayLog.playTime(player);
        PlayLogData.Hold aboard = hold(pod, NOTHING_ABOARD);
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
                Map.of());
        state.dives.put(player.getUUID(), dive);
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
        ServerPlayer pilot = server.getPlayerList().getPlayer(dive.pilot());
        PlayLogData.Dive now = pilot == null
                ? dive
                : dive.at(PlayLog.playTime(pilot), found.isPresent() && pilot.getVehicle() == found.get());
        state.dives.put(now.pilot(), now);
        PlayLogData.get(server).changed();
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
        state.dives.put(seen.pilot(), seen);
        if (now.reach().layer() == 0 && reach.layer() > 0) {
            Losses.wayBack(server, state, seen);
        }
        if (PlayLog.home(server, pod)) {
            arrive(server, state, seen, pod.fuel());
        }
    }

    private static PlayLogData.Dive cameHome(PlayLogData.Dive dive, float fuel) {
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
        state.dives.put(home.pilot(), home);
        PlayLogData.get(server).changed();
        if (home.hold().count() == 0) {
            end(server, state, home, PlayLogData.Result.NOTHING, 0, 0);
        }
    }

    /** The hold of each of {@code pods} is being sold: ends the dive of each. */
    static void selling(MinecraftServer server, List<PodEntity> pods) {
        PlayLog.state(server).ifPresent(state -> {
            for (PodEntity pod : pods) {
                of(state, pod).filter(dive -> !dive.arrived()).ifPresent(dive -> look(server, state, dive));
                of(state, pod).ifPresent(dive -> {
                    PlayLogData.Dive home = dive.arrived() ? dive : cameHome(dive, pod.fuel());
                    PlayLogData.Hold sold = hold(pod, home.hold());
                    boolean atDepth = OutpostRates.atDepth(pod.level(), pod.getBlockY());
                    long dollars = atDepth ? sold.outpostDollars() : sold.colonyDollars();
                    long before = atDepth
                            ? home.before().outpostDollars()
                            : home.before().colonyDollars();
                    if (dollars > 0) {
                        end(server, state, home, PlayLogData.Result.SALE, dollars, Math.min(before, dollars));
                    }
                });
            }
        });
    }

    /** Ore has been taken from {@code pods}: a dive whose hold that emptied, at home, ends with where it went. */
    static void taken(MinecraftServer server, List<PodEntity> pods, MarketEvents.Way way, long paid) {
        PlayLog.state(server).ifPresent(state -> {
            PlayLogData.Result result = switch (way) {
                case WITHDRAWN -> PlayLogData.Result.WITHDRAWN;
                case ORDER -> PlayLogData.Result.ORDER;
            };
            long left = paid;
            for (PodEntity pod : pods) {
                Optional<PlayLogData.Dive> dive = of(state, pod);
                if (dive.isEmpty() || !empty(pod) || !PlayLog.home(server, pod)) {
                    continue;
                }
                PlayLogData.Dive home = dive.get().arrived() ? dive.get() : cameHome(dive.get(), pod.fuel());
                end(server, state, home, result, left, 0);
                left = 0;
            }
        });
    }

    static void teleported(MinecraftServer server, PodEntity pod) {
        PlayLog.state(server)
                .ifPresent(state -> of(state, pod)
                        .filter(dive -> !dive.arrived())
                        .ifPresent(dive -> {
                            state.dives.put(dive.pilot(), dive.tookTheTeleporter());
                            PlayLogData.get(server).changed();
                        }));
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
                            state.dives.put(dive.pilot(), dive.losing(hull));
                            PlayLogData.get(level.getServer()).changed();
                        }));
    }

    /** {@code pod} is lost: ends its dive, on its own pilot's clock whoever had the controls. */
    static void wrecked(MinecraftServer server, PlayLogData.State state, PodEntity pod) {
        of(state, pod).ifPresent(open -> {
            ServerPlayer pilot = server.getPlayerList().getPlayer(open.pilot());
            PlayLogData.Dive timed = pilot == null
                    ? open
                    : open.at(PlayLog.playTime(pilot), !open.arrived() && pilot.getVehicle() == pod);
            PlayLogData.Reach reach = deeper(timed.reach(), pod);
            PlayLogData.Dive last =
                    timed.looked(timed.crew(), timed.build(), reach, hold(pod, timed.hold()), timed.burn());
            if (open.reach().layer() == 0 && reach.layer() > 0) {
                Losses.wayBack(server, state, last);
            }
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
        JsonObject line = PlayLog.line("dive", PlayLog.number(server, state, dive.pilot()), dive.seen());
        JsonArray crew = new JsonArray();
        dive.crew().forEach(member -> crew.add(PlayLog.number(server, state, member)));
        line.add("crew", crew);
        line.addProperty("start_minutes", PlayLog.minutesOf(dive.start()));
        line.addProperty("seconds", dive.aboard() / 20);
        build(line, dive.build());
        line.addProperty("layer", dive.reach().layer());
        line.addProperty("zone", dive.reach().zone());
        line.addProperty("depth", dive.reach().depth());
        line.addProperty("litres", PlayLog.tenths(dive.burn().litres()));
        JsonObject hull = new JsonObject();
        new TreeMap<>(dive.hull())
                .forEach((cause, amount) -> hull.addProperty(PlayLogData.word(cause), PlayLog.tenths(amount)));
        line.add("hull", hull);
        JsonObject ores = new JsonObject();
        new TreeMap<>(dive.hold().ores()).forEach((ore, held) -> {
            int gained = held - dive.before().ores().getOrDefault(ore, 0);
            if (gained > 0) {
                ores.addProperty(ore, gained);
            }
        });
        line.add("ores", ores);
        line.addProperty("dollars", dollars);
        line.addProperty("carried", carried);
        dive.ended().ifPresent(why -> line.addProperty("ended", PlayLogData.word(why)));
        line.addProperty("result", PlayLogData.word(result));
        PlayLog.write(line);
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

    static void build(JsonObject line, PlayLogData.Build build) {
        line.addProperty("chassis", build.chassis());
        JsonObject parts = new JsonObject();
        new TreeMap<>(build.parts()).forEach(parts::addProperty);
        line.add("parts", parts);
    }

    private static PlayLogData.Reach deeper(PlayLogData.Reach reach, PodEntity pod) {
        Optional<LayerChain.Band> band = LayerChain.layerAt(pod.level(), pod.getBlockY());
        int depth = Depth.of(pod.level(), pod.getBlockY());
        if (band.isEmpty() || (reach.layer() > 0 && depth <= reach.depth())) {
            return reach;
        }
        String zone = Zones.of(pod.level(), pod.getBlockY())
                .map(found -> found.id().getPath())
                .orElse("");
        return new PlayLogData.Reach(band.get().layer(), zone, depth);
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
        Map<String, Integer> ores = new HashMap<>();
        long colony = 0;
        long outpost = 0;
        for (PodCargo.Entry entry : cargo.entries()) {
            Optional<OreType> ore = OreRegistry.typeOf(entry.stack());
            if (ore.isPresent()) {
                int count = entry.stack().getCount();
                ores.merge(ore.get().itemId().getPath(), count, Integer::sum);
                colony += OutpostRates.colonyOrePrice(ore.get()) * count;
                outpost += OutpostRates.outpostOrePrice(ore.get()) * count;
            }
        }
        for (ItemStack find : cargo.finds()) {
            var kind = FindRegistry.findOf(find).orElseThrow().kind();
            colony += OutpostRates.colonyFindPrice(kind) * find.getCount();
            outpost += OutpostRates.outpostFindPrice(kind) * find.getCount();
            ores.merge("finds", find.getCount(), Integer::sum);
        }
        return new PlayLogData.Hold(
                ores,
                colony,
                outpost,
                cargo.occupied() >= PodStats.of(pod).cargoSlots(),
                PodLoad.of(pod).cannotClimb());
    }
}
