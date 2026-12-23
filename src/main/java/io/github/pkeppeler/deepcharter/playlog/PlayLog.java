package io.github.pkeppeler.deepcharter.playlog;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.fuel.FuelPump;
import io.github.pkeppeler.deepcharter.handbook.HandbookTriggers;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarEvents;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.terminal.TerminalEvents;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeEvents;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.Nullable;

/**
 * Writes the play log (#2317, ADR 0231). It listens to the events of the features that own each deed, and once each
 * {@link PlayLogTuning#pollTicks} looks at who is piloting and at the dives still out. Nothing runs for a block or for
 * an entity on a tick.
 *
 * <p>A dive starts when a survival player pilots a pod, other than a tug, outside the colony and every outpost. It is
 * the pilot's: a pilot has one at a time, others aboard are its crew, and a second pilot of the same pod starts none.
 * It comes home when the pod is in the colony or an outpost. With an empty hold it ends there; with a haul it ends at
 * the sale, or as kept when it goes out again. A wreck ends it, and so does its pilot diving in another pod. One that
 * never comes home waits in {@link PlayLogData}, through logoffs and restarts, and its time is the pilot's play time,
 * so time away does not count. A dive that never reached a layer is not written.
 *
 * <p>Every callback is on a gameplay path, so none of them throws.
 */
public final class PlayLog {
    /** The version each line carries. */
    public static final int LINE_VERSION = 1;

    static final String FILE_NAME = "deepcharter-playlog.jsonl";

    /** Actions that sell nothing bought: a sale, and the hangar's prices of a loss, which the way back carries. */
    private static final Set<Identifier> NOT_PURCHASES = Set.of(
            OreProcessor.SELL_CARGO,
            OreProcessor.SELL_INVENTORY,
            HangarTerminal.RESTORE_WRECK,
            HangarTerminal.WRITE_OFF,
            HangarTerminal.CONFIRM_WRITE_OFF);

    private static final Set<String> FAILED = new HashSet<>();

    private static @Nullable PlayLogFile file;

    /** What the action now running has taken from an account; null when it has touched none. */
    private static @Nullable Spend pending;

    private PlayLog() {}

    /** @param part the pod part bought, when it was one */
    private record Spend(long price, long account, @Nullable String part) {}

    static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            pending = null;
            FAILED.clear();
            file = new PlayLogFile(path(server), PlayLogTuning.DEFAULT.maxBytes());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            pending = null;
            file = null;
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> guard(
                "join",
                () -> state(server).ifPresent(state -> {
                    number(server, state, handler.getPlayer().getUUID());
                })));
        ServerTickEvents.END_SERVER_TICK.register(server -> guard("tick", () -> {
            if (pending != null) {
                // Money taken by something that is no terminal action.
                purchase(server, null, "other");
            }
            if (server.getTickCount() % PlayLogTuning.DEFAULT.pollTicks() == 0) {
                poll(server);
            }
        }));
        PodEvents.HULL_LOST.register((pod, cause, amount) -> guard("hull", () -> hullLost(pod, cause.name(), amount)));
        PodEvents.HULL_DEPLETED.register(pod -> guard("tug", () -> {
            // A tug leaves no wreck: it is lost here.
            if (pod.chassis().isTug() && pod.level() instanceof ServerLevel level) {
                lost(level.getServer(), pod);
            }
        }));
        WreckEvents.WRECKED.register(pod -> guard("wreck", () -> {
            if (pod.level() instanceof ServerLevel level) {
                lost(level.getServer(), pod);
            }
        }));
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> guard("unload", () -> {
            if (entity instanceof PodEntity pod && pod.getRemovalReason() == Entity.RemovalReason.DISCARDED) {
                scrapped(level.getServer(), pod.getUUID());
            }
        }));
        HangarEvents.RESTORED.register((server, player, pod) -> guard(
                "restore",
                () -> recovered(
                        server,
                        pod.getUUID(),
                        "restored",
                        HangarTuning.DEFAULT.restoreCost(pod.chassis()).money())));
        CharterEvents.ACCOUNT_CHANGED.register((server, charter, delta) -> guard("account", () -> {
            if (delta <= 0) {
                long before = pending == null ? 0 : pending.price();
                String part = pending == null ? null : pending.part();
                pending = new Spend(before - delta, charter.account(), part);
            }
        }));
        UpgradeEvents.BOUGHT.register((server, player, pod, track, tier) -> guard("part", () -> {
            if (pending != null) {
                pending = new Spend(pending.price(), pending.account(), track.id() + "_" + tier);
            }
        }));
        TerminalEvents.ACTED.register((server, type, player, action) -> guard("action", () -> {
            if (action.equals(OreProcessor.SELL_CARGO) || action.equals(OreProcessor.SELL_INVENTORY)) {
                sold(server);
            }
            if (pending == null) {
                return;
            }
            if (action.equals(HangarTerminal.WRITE_OFF) || action.equals(HangarTerminal.CONFIRM_WRITE_OFF)) {
                writtenOff(server, player.getUUID());
            }
            if (NOT_PURCHASES.contains(action)) {
                pending = null;
                return;
            }
            // A new Mole and a tug may go on the debt, which the account does not show.
            if (action.equals(HangarTerminal.TAKE_MOLE)) {
                pending = new Spend(HangarTuning.DEFAULT.newMolePrice(), pending.account(), pending.part());
            } else if (action.equals(HangarTerminal.BUY_TUG)) {
                pending = new Spend(HangarTuning.DEFAULT.tugPrice(), pending.account(), pending.part());
            }
            purchase(server, player, type.id().getPath() + "/" + action.getPath());
        }));
    }

    /** The log of the running world. */
    public static java.nio.file.Path path(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(FILE_NAME);
    }

    /** One look at the dives still out and at who is piloting. The server does this itself. */
    // test-seam: a test plays a dive on one tick, with its own saved data, and looks when it has moved the pod
    public static void poll(MinecraftServer server) {
        Optional<PlayLogData.State> read = state(server);
        if (read.isEmpty()) {
            return;
        }
        PlayLogData.State state = read.get();
        for (PlayLogData.Loss loss : List.copyOf(state.losses.values())) {
            guard("tow", () -> towedHome(server, state, loss));
        }
        for (PlayLogData.Dive dive : List.copyOf(state.dives.values())) {
            // One dive's failure is logged and the others are still looked at.
            guard("dive", () -> look(server, state, dive));
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            guard("start", () -> start(server, state, player));
        }
    }

    private static void start(MinecraftServer server, PlayLogData.State state, ServerPlayer player) {
        if (!(player.getVehicle() instanceof PodEntity pod)
                || pod.getControllingPassenger() != player
                || !player.gameMode.isSurvival()
                || pod.chassis().isTug()
                || Wrecks.isWreck(pod)
                || home(server, pod)) {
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
            end(
                    server,
                    state,
                    held,
                    held.arrived() ? "kept" : "left_pod",
                    held.hold().colonyDollars());
        }
        long now = playTime(player);
        PlayLogData.Dive dive = new PlayLogData.Dive(
                player.getUUID(),
                pod.getUUID(),
                List.of(),
                now,
                now,
                false,
                "",
                build(pod),
                new PlayLogData.Reach(0, "", 0),
                new PlayLogData.Hold(Map.of(), 0, 0, false, false),
                new PlayLogData.Burn(0, FuelPump.litres(pod), pod.stranded()),
                Map.of());
        state.dives.put(player.getUUID(), dive);
        look(server, state, dive);
    }

    /** Looks at one dive still out, where its pod can be found. */
    private static void look(MinecraftServer server, PlayLogData.State state, PlayLogData.Dive dive) {
        Optional<PodEntity> found = find(server, dive.pod());
        if (found.isEmpty() || Wrecks.isWreck(found.get())) {
            return;
        }
        PodEntity pod = found.get();
        boolean home = home(server, pod);
        if (dive.arrived()) {
            if (!home) {
                end(server, state, dive, "kept", dive.hold().colonyDollars());
            }
            return;
        }
        ServerPlayer pilot = server.getPlayerList().getPlayer(dive.pilot());
        long now = pilot == null ? dive.seen() : playTime(pilot);
        List<UUID> crew = new ArrayList<>(dive.crew());
        for (Entity passenger : pod.getPassengers()) {
            if (passenger instanceof ServerPlayer aboard
                    && !aboard.getUUID().equals(dive.pilot())
                    && !crew.contains(aboard.getUUID())) {
                crew.add(aboard.getUUID());
            }
        }
        float inTank = FuelPump.litres(pod);
        PlayLogData.Burn burn = new PlayLogData.Burn(
                dive.burn().litres() + Math.max(0, dive.burn().inTank() - inTank),
                inTank,
                dive.burn().stranded() || pod.stranded());
        PlayLogData.Reach reach = deeper(dive.reach(), pod);
        PlayLogData.Dive seen = dive.seenAs(crew, now, build(pod), reach, hold(pod, dive.hold()), burn);
        state.dives.put(dive.pilot(), seen);
        PlayLogData.get(server).changed();
        if (dive.reach().layer() == 0 && reach.layer() > 0) {
            wayBack(server, state, seen);
        }
        if (home) {
            arrive(server, state, seen, pod);
        }
    }

    private static void arrive(MinecraftServer server, PlayLogData.State state, PlayLogData.Dive dive, PodEntity pod) {
        String why;
        if (dive.burn().stranded() || PodFuel.isLow(pod.fuel())) {
            why = "fuel";
        } else if (dive.hold().full()) {
            why = "full_hold";
        } else if (dive.hold().heavy()) {
            why = "weight";
        } else {
            why = "turned_back";
        }
        PlayLogData.Dive home = dive.cameHome(why);
        state.dives.put(home.pilot(), home);
        PlayLogData.get(server).changed();
        if (home.hold().count() == 0) {
            end(server, state, home, "nothing", 0);
        }
    }

    /** A sale has run: every dive whose haul has left its hold at home was sold. */
    private static void sold(MinecraftServer server) {
        state(server).ifPresent(state -> {
            for (PlayLogData.Dive dive : List.copyOf(state.dives.values())) {
                Optional<PodEntity> found = find(server, dive.pod());
                if (dive.hold().count() == 0
                        || found.isEmpty()
                        || !home(server, found.get())
                        || !found.get().cargo().isReadable()
                        || !found.get().cargo().entries().isEmpty()
                        || !found.get().cargo().finds().isEmpty()) {
                    continue;
                }
                PodEntity pod = found.get();
                if (!dive.arrived()) {
                    arrive(server, state, dive, pod);
                }
                PlayLogData.Dive home = state.dives.get(dive.pilot());
                if (home != null) {
                    boolean atDepth = OutpostRates.atDepth(pod.level(), pod.getBlockY());
                    end(
                            server,
                            state,
                            home,
                            "sale",
                            atDepth ? home.hold().outpostDollars() : home.hold().colonyDollars());
                }
            }
        });
    }

    private static void end(
            MinecraftServer server, PlayLogData.State state, PlayLogData.Dive dive, String result, long dollars) {
        state.dives.remove(dive.pilot());
        PlayLogData.get(server).changed();
        if (dive.reach().layer() == 0) {
            return;
        }
        JsonObject line = line("dive", number(server, state, dive.pilot()), dive.seen());
        JsonArray crew = new JsonArray();
        dive.crew().forEach(member -> crew.add(number(server, state, member)));
        line.add("crew", crew);
        line.addProperty("seconds", (dive.seen() - dive.start()) / 20);
        build(line, dive.build());
        line.addProperty("layer", dive.reach().layer());
        line.addProperty("zone", dive.reach().zone());
        line.addProperty("depth", dive.reach().depth());
        line.addProperty("litres", tenths(dive.burn().litres()));
        JsonObject hull = new JsonObject();
        new TreeMap<>(dive.hull()).forEach((cause, amount) -> hull.addProperty(cause, tenths(amount)));
        line.add("hull", hull);
        JsonObject ores = new JsonObject();
        new TreeMap<>(dive.hold().ores()).forEach(ores::addProperty);
        line.add("ores", ores);
        line.addProperty("dollars", dollars);
        line.addProperty("ended", result.equals("wreck") || dive.ended().isEmpty() ? result : dive.ended());
        line.addProperty("result", result);
        write(line);
    }

    private static void hullLost(PodEntity pod, String cause, float amount) {
        if (!(pod.level() instanceof ServerLevel level)) {
            return;
        }
        state(level.getServer()).ifPresent(state -> {
            for (PlayLogData.Dive dive : List.copyOf(state.dives.values())) {
                if (dive.pod().equals(pod.getUUID()) && !dive.arrived()) {
                    Map<String, Float> hull = new HashMap<>(dive.hull());
                    hull.merge(cause.toLowerCase(java.util.Locale.ROOT), amount, Float::sum);
                    state.dives.put(dive.pilot(), dive.losing(hull));
                    PlayLogData.get(level.getServer()).changed();
                }
            }
        });
    }

    /** A pod is a wreck, or a tug is lost: ends its dive and writes the loss. */
    private static void lost(MinecraftServer server, PodEntity pod) {
        state(server).ifPresent(state -> {
            Optional<UUID> owner = HangarData.readable(server)
                    .flatMap(data -> data.slotHolding(pod.getUUID()))
                    .map(HangarData.Slot::player);
            Optional<PlayLogData.Dive> dive = state.dives.values().stream()
                    .filter(open -> open.pod().equals(pod.getUUID()))
                    .findFirst();
            UUID pilot;
            if (pod.getControllingPassenger() instanceof ServerPlayer rider) {
                if (!rider.gameMode.isSurvival()) {
                    return;
                }
                pilot = rider.getUUID();
            } else {
                pilot = dive.map(PlayLogData.Dive::pilot).or(() -> owner).orElse(null);
            }
            if (pilot == null) {
                return;
            }
            ServerPlayer online = server.getPlayerList().getPlayer(pilot);
            long now = online != null
                    ? playTime(online)
                    : dive.map(PlayLogData.Dive::seen).orElse(0L);
            PlayLogData.Reach reach =
                    deeper(dive.map(PlayLogData.Dive::reach).orElse(new PlayLogData.Reach(0, "", 0)), pod);
            PlayLogData.Hold hold = hold(
                    pod, dive.map(PlayLogData.Dive::hold).orElse(new PlayLogData.Hold(Map.of(), 0, 0, false, false)));
            dive.ifPresent(open -> {
                PlayLogData.Dive last = open.seenAs(open.crew(), now, open.build(), reach, hold, open.burn());
                if (open.reach().layer() == 0 && reach.layer() > 0) {
                    wayBack(server, state, last);
                }
                end(server, state, last, "wreck", 0);
            });
            int layer = LayerChain.layerAt(pod.level(), pod.getBlockY())
                    .map(LayerChain.Band::layer)
                    .orElse(0);
            String zone = Zones.of(pod.level(), pod.getBlockY())
                    .map(found -> found.id().getPath())
                    .orElse("");
            JsonObject line = line("loss", number(server, state, pilot), now);
            build(line, build(pod));
            line.addProperty("layer", layer);
            line.addProperty("zone", zone);
            line.addProperty("depth", Math.max(0, Depth.of(pod.level(), pod.getBlockY())));
            line.addProperty("dollars_lost", hold.colonyDollars());
            write(line);
            state.losses.put(
                    pod.getUUID(),
                    new PlayLogData.Loss(
                            pod.getUUID(), pilot, owner, now, pod.chassis().id(), layer, zone, "", 0));
            PlayLogData.get(server).changed();
        });
    }

    /** Records that a wreck has been brought home, which is seen now or not at all: its chunk may unload again. */
    private static void towedHome(MinecraftServer server, PlayLogData.State state, PlayLogData.Loss loss) {
        if (loss.outcome().isEmpty()
                && find(server, loss.pod())
                        .filter(pod -> Wrecks.isWreck(pod) && home(server, pod))
                        .isPresent()) {
            state.losses.put(loss.pod(), loss.became("towed_home", 0));
            PlayLogData.get(server).changed();
        }
    }

    /** The pilot of {@code dive} is down again: says what became of each pod they lost before it. */
    private static void wayBack(MinecraftServer server, PlayLogData.State state, PlayLogData.Dive dive) {
        for (PlayLogData.Loss loss : List.copyOf(state.losses.values())) {
            if (!loss.pilot().equals(dive.pilot()) || loss.at() > dive.start()) {
                continue;
            }
            JsonObject line = line("back", number(server, state, loss.pilot()), dive.start());
            line.addProperty("chassis", loss.chassis());
            line.addProperty("layer", loss.layer());
            line.addProperty("zone", loss.zone());
            line.addProperty("outcome", loss.outcome().isEmpty() ? "left" : loss.outcome());
            line.addProperty("dollars", loss.cost());
            line.addProperty("after_minutes", minutesOf(dive.start() - loss.at()));
            write(line);
            state.losses.remove(loss.pod());
            PlayLogData.get(server).changed();
        }
    }

    /** Neither restored nor given up at a price: what a scrap or a write-off can still end. */
    private static boolean unpaid(PlayLogData.Loss loss) {
        return !loss.outcome().equals("restored") && loss.cost() == 0;
    }

    private static void recovered(MinecraftServer server, UUID pod, String outcome, long dollars) {
        state(server).ifPresent(state -> {
            PlayLogData.Loss loss = state.losses.get(pod);
            if (loss != null) {
                state.losses.put(pod, loss.became(outcome, dollars));
                PlayLogData.get(server).changed();
            }
        });
    }

    /** A pod was taken out of the world: a lost one that nothing has recovered is given up. */
    private static void scrapped(MinecraftServer server, UUID pod) {
        state(server).ifPresent(state -> {
            PlayLogData.Loss loss = state.losses.get(pod);
            // A tug's loss takes it out of the world at once, which gives nothing up.
            if (loss != null && unpaid(loss) && !loss.chassis().equals("tug")) {
                recovered(server, pod, "given_up", 0);
            }
        });
    }

    /** {@code player} wrote their Mole off: its wreck may not be loaded, so it is found by who held it. */
    private static void writtenOff(MinecraftServer server, UUID player) {
        state(server).ifPresent(state -> {
            for (PlayLogData.Loss loss : List.copyOf(state.losses.values())) {
                if (unpaid(loss)
                        && loss.owner().filter(player::equals).isPresent()
                        && loss.chassis().equals("mole")) {
                    recovered(server, loss.pod(), "given_up", HangarTuning.DEFAULT.writeOffCost());
                }
            }
        });
    }

    /** Writes the purchase {@link #pending} holds, and forgets it. */
    private static void purchase(MinecraftServer server, @Nullable ServerPlayer player, String action) {
        Spend spend = pending;
        pending = null;
        if (spend == null
                || (spend.price() <= 0 && spend.part() == null)
                || (player != null && !player.gameMode.isSurvival())) {
            return;
        }
        state(server).ifPresent(state -> {
            JsonObject line = player == null
                    ? line("purchase", 0, 0)
                    : line("purchase", number(server, state, player.getUUID()), playTime(player));
            String part = spend.part();
            line.addProperty("kind", part == null ? "other" : "part");
            line.addProperty("what", part == null ? action : part);
            line.addProperty("price", spend.price());
            line.addProperty("account", spend.account());
            write(line);
        });
    }

    /** The start of every line: {@code played} is the player's play time when what it tells of happened. */
    private static JsonObject line(String type, int player, long played) {
        JsonObject line = new JsonObject();
        line.addProperty("v", LINE_VERSION);
        line.addProperty("type", type);
        line.addProperty("player", player);
        line.addProperty("minutes", minutesOf(played));
        return line;
    }

    private static void write(JsonObject line) {
        if (file != null) {
            file.append(line.toString());
        }
    }

    private static Optional<PlayLogData.State> state(MinecraftServer server) {
        return PlayLogData.get(server).readable();
    }

    /** The player's number, from 1 in the order they joined. */
    private static int number(MinecraftServer server, PlayLogData.State state, UUID player) {
        if (!state.players.contains(player)) {
            state.players.add(player);
            PlayLogData.get(server).changed();
        }
        return state.players.indexOf(player) + 1;
    }

    /** The pod of {@code id} where it is loaded. */
    private static Optional<PodEntity> find(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            // entity-query: a miss is harmless: the dive or the loss stays in the saved data for the next look
            if (level.getEntity(id) instanceof PodEntity pod) {
                return Optional.of(pod);
            }
        }
        return Optional.empty();
    }

    /** In the colony, or in an outpost's hall. */
    private static boolean home(MinecraftServer server, PodEntity pod) {
        if (Colony.placed(server)
                .filter(colony -> HandbookTriggers.inColony(pod, colony))
                .isPresent()) {
            return true;
        }
        OutpostData outposts = OutpostData.get(server);
        return outposts.isReadable()
                && outposts.all().stream()
                        .anyMatch(outpost -> outpost.dimension() == pod.level().dimension()
                                && outpost.contains(pod.blockPosition()));
    }

    private static PlayLogData.Build build(PodEntity pod) {
        Map<String, Integer> parts = new HashMap<>();
        for (ComponentTrack track : ComponentTrack.values()) {
            int tier = PodComponents.effectiveTier(pod, track);
            if (tier > 0) {
                parts.put(track.id(), tier);
            }
        }
        return new PlayLogData.Build(pod.chassis().id(), parts);
    }

    private static void build(JsonObject line, PlayLogData.Build build) {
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

    /** The hold as it is, or {@code otherwise} when this build cannot read it. */
    private static PlayLogData.Hold hold(PodEntity pod, PlayLogData.Hold otherwise) {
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
        for (var find : cargo.finds()) {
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

    private static long playTime(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
    }

    private static double minutesOf(long ticks) {
        return Math.round(ticks / 120.0) / 10.0;
    }

    private static double tenths(float value) {
        return Math.round(value * 10.0) / 10.0;
    }

    /** Runs {@code body}; a failure is logged once for each {@code what} and goes no further. */
    private static void guard(String what, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException e) {
            if (FAILED.add(what)) {
                DeepCharter.LOGGER.error("Play log: {} failed; the game is unaffected", what, e);
            }
        }
    }
}
