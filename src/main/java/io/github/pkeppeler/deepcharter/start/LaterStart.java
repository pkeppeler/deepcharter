package io.github.pkeppeler.deepcharter.start;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.BuildingPower;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.economy.LaterStartMoney;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLines;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.RoadArrival;
import io.github.pkeppeler.deepcharter.hangar.TowJob;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.outpost.OutpostBuilder;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.rampup.RampUp;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.start.StartData.Started;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitTracks;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.surface.SalvageLots;
import io.github.pkeppeler.deepcharter.terminal.TerminalActivity;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.transmission.Radio;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionData;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.ShrineWreck;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Starts a new world at a later {@link Stage} (#2345, ADR 0232). {@link #begin} lights the town and marks the world;
 * the rest follows as the server ticks, the same way for who is online then and for who joins later: each player is
 * brought to town and signed on to the one charter, the hangar issues them the Mole every player is due, and their kit
 * goes on it. The shafts are dug a few slabs a tick.
 *
 * <p>What a stage writes, and what it leaves as a new world has it, is the table of ADR 0232: a new saved state belongs
 * there.
 */
public final class LaterStart {
    /** How often, in ticks, players and pods are looked at: a second. */
    private static final int CHECK_TICKS = 20;

    /** Slabs dug in a tick: a 16-block slab and its shell are about 50 block reads. */
    private static final int SLABS_PER_TICK = 4;

    /** Nobody may stand this near the mouth of a shaft while its first rows go, in blocks. */
    private static final double MOUTH_CLEAR = 5;

    private static final int MOUTH_ROWS = 4;

    /** Blocks east of the hangar's middle, before its door, round which the pods stand that the bay has no room for. */
    private static final int APRON_EAST = 16;

    /** Blocks from the middle of a slab or a hall to the farthest block its digging reads. */
    private static final int REACH = 7;

    /**
     * Play time, in ticks, after which a world is no longer new: 20 minutes. By then the normal start has handed out
     * a Mole, and friends who are slow to join are in.
     */
    private static final long NEW_WORLD_TICKS = 20 * 60 * 20;

    private static final String CHARTER_NAME = "Later Start";

    /** A player who has not come to town this many ticks after they were sent is sent again. */
    private static final int TRAVEL_TICKS = 200;

    /** Players on their way to town, with the server tick they were sent. */
    private static final Map<UUID, Integer> TRAVELLING = new HashMap<>();

    /** What has failed since the server started, so that each is told once. */
    private static final Set<String> FAILED = new HashSet<>();

    /** Players told that their bigger pod waits for room. */
    private static final Set<UUID> NO_ROOM = new HashSet<>();

    /** The chunk a dig waits for, so that it is asked for once. */
    private static Optional<ChunkPos> asked = Optional.empty();

    private LaterStart() {}

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(LaterStart::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            TRAVELLING.clear();
            FAILED.clear();
            NO_ROOM.clear();
            asked = Optional.empty();
        });
    }

    /** Whether this world was started late. Data of another build says that it was. Never throws. */
    public static boolean began(MinecraftServer server) {
        StartData data = StartData.get(server);
        return !data.isReadable() || data.started().isPresent();
    }

    /** Starts the world at {@code stage}, or answers why not, with nothing changed. */
    public static Optional<Component> begin(MinecraftServer server, Stage stage) {
        Optional<String> refusal = refusal(server);
        if (refusal.isPresent()) {
            return Optional.of(Component.translatable("deepcharter.start.refusal." + refusal.get()));
        }
        int crew = server.getPlayerList().getPlayerCount();
        int minutes = StageKits.of(stage, crew).minutes();
        StartData.get(server).begin(stage, crew);
        TownPower.get(server).lightAtOnce();
        for (Building building : Building.values()) {
            if (wokenBefore(building, stage) && Buildings.stands(server, building)) {
                BuildingPower.get(server).wakeAtOnce(building);
            }
        }
        TownLights.redraw(server);
        TerminalActivity.syncLoaded();
        RampUp.leaveOut(server);
        PlayLog.startedAt(stage.getSerializedName(), crew, minutes);
        DeepCharter.LOGGER.info("Later start: {} for a crew of {}", stage.getSerializedName(), crew);
        return Optional.empty();
    }

    /** Why this world cannot start late, as the end of a {@code deepcharter.start.refusal} key. */
    private static Optional<String> refusal(MinecraftServer server) {
        StartData data = StartData.get(server);
        Optional<HangarData> hangar = HangarData.readable(server);
        if (!data.isReadable()
                || hangar.isEmpty()
                || !TownPower.get(server).isReadable()
                || !BuildingPower.get(server).isReadable()
                || !Charters.isReadable(server)
                || !TransmissionData.get(server).isReadable()
                || !HandbookProgressData.get(server).isReadable()
                || !Serials.get(server).isReadable()) {
            return Optional.of("unreadable");
        }
        if (data.started().isPresent()) {
            return Optional.of("started");
        }
        if (LayerChain.campaignLayersIn(server.overworld()).isEmpty()
                || ObjectiveLines.digGround(server).isEmpty()) {
            return Optional.of("no_colony");
        }
        if (server.getPlayerList().getPlayerCount() == 0) {
            return Optional.of("no_players");
        }
        Collection<Charter> charters = Charters.allOrThrow(server);
        int layerOne = LayerChain.topDepth(server.overworld(), 1);
        if (RampUp.anyMark(server)
                || charters.stream()
                        .anyMatch(charter ->
                                charter.account() > 0 || charter.debt() > 0 || charter.deepestPoint() >= layerOne)) {
            return Optional.of("played");
        }
        if (RampUp.longestPlayed(server) > NEW_WORLD_TICKS) {
            return Optional.of("long");
        }
        if (TownPower.get(server).powered()) {
            return Optional.of("power");
        }
        HangarData.State pods = hangar.get().state();
        if (!pods.issued().isEmpty()
                || !pods.moles().isEmpty()
                || !pods.reissued().isEmpty()) {
            return Optional.of("mole");
        }
        if (charters.size() > 1) {
            return Optional.of("charters");
        }
        // Nobody can sign on to one whose crew has left.
        return charters.stream().anyMatch(Charter::dormant) ? Optional.of("dormant") : Optional.empty();
    }

    /** Whether a crew has put {@code building}'s fuse in by {@code stage}: it has been past where the fuse turns up. */
    private static boolean wokenBefore(Building building, Stage stage) {
        // One with no place in the dig is the first tow's (#2204), which every crew has done by the first stage.
        return FuseFinds.where(building)
                .map(where -> where.layer() < stage.layer()
                        || (where.layer() == stage.layer()
                                && where instanceof FuseFinds.Where.Dig dig
                                && dig.zone() < stage.zone()))
                .orElse(true);
    }

    private static void tick(MinecraftServer server) {
        StartData data = StartData.get(server);
        Optional<Started> started = data.started();
        if (started.isEmpty()) {
            return;
        }
        guard(server, "shafts", () -> dig(server, data, started.get()));
        // Every tick: a pilot can be through and up again within a second.
        guard(server, "goal", () -> lookForGoals(server, data, started.get()));
        if (server.getTickCount() % CHECK_TICKS != 0) {
            return;
        }
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            UUID id = player.getUUID();
            int now = server.getTickCount();
            if (started.get().isDue(id)
                    && player.isAlive()
                    && now - TRAVELLING.getOrDefault(id, now - TRAVEL_TICKS) >= TRAVEL_TICKS) {
                TRAVELLING.put(id, now);
                orGiveUp(server, data, player, () -> bringToTown(server, data, started.get(), player));
            }
        }
        for (UUID id : started.get().unfitted()) {
            guard(server, "pod", () -> fitOut(server, data, id));
        }
        if (started.get().badger()) {
            guard(server, "badger", () -> {
                // Here too, not only as it is handed out: a world may have been started late by an older build.
                started.get().charter().ifPresent(charter -> ShrineWreck.serve(server, charter));
                ShrineWreck.takeBack(server.overworld());
            });
        }
    }

    private static void bringToTown(MinecraftServer server, StartData data, Started started, ServerPlayer player) {
        // Asked first, so that nobody is taken to town for nothing.
        Optional<CharterRefusal> refusal = refusalOf(server, started, player.getUUID());
        if (refusal.isPresent()) {
            giveUp(data, player, refusal.get());
            return;
        }
        RoadArrival.toTown(server, player, () -> orGiveUp(server, data, player, () -> signOn(server, data, player)));
    }

    /** Runs {@code body}; if it throws, gives up, since every further try would take {@code player} back to town. */
    private static void orGiveUp(MinecraftServer server, StartData data, ServerPlayer player, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error("Later start: player {} could not be signed on", player.getUUID(), e);
            tell(server, "sign_on");
            if (data.started()
                    .filter(started -> started.isDue(player.getUUID()))
                    .isPresent()) {
                giveUp(
                        data,
                        player,
                        Component.translatable(
                                "deepcharter.start.refused",
                                Component.translatable("deepcharter.start.refused.failed")));
            }
        }
    }

    /** Gives {@code player}, who has just come to town, their share of the stage but the pod. */
    private static void signOn(MinecraftServer server, StartData data, ServerPlayer player) {
        Started started = data.started().orElseThrow();
        UUID id = player.getUUID();
        if (!started.isDue(id)) {
            return;
        }
        CharterId charter = charterOf(server, started).orElseGet(CharterId::random);
        if (started.charter().isEmpty()) {
            passTo(server, started, charter);
        }
        // Before they sign on, so that what listens to that finds nothing to tell them.
        TransmissionTriggers.file(server, charter, id);
        SalvageLots.grantUntold(server, id);
        HaulRoad.walkedBy(server, id);
        Radio.heardAll(player);
        ObjectiveMemory.practised(player, Optional.empty());
        Optional<CharterRefusal> refusal = join(server, player, charter);
        if (refusal.isPresent()) {
            giveUp(data, player, refusal.get());
            return;
        }
        if (started.charter().isEmpty()) {
            // Paid before it is recorded: a payment that fails is made at the next try.
            requireDone(LaterStartMoney.put(server, charter, started.stage(), started.crew()));
            data.setCharter(charter);
            Charters.recordDeepestPoint(
                    server,
                    charter,
                    Depth.of(server.overworld(), StageShaft.foot(server.overworld(), started.stage())));
        }
        data.add(id);
        StageKits.Rig rig = rigOf(data, id);
        wear(player, rig.suit());
        for (Consumable tool : rig.tools()) {
            ItemStack stack = new ItemStack(RepairRegistry.item(tool));
            if (!player.getInventory().add(stack)) {
                player.spawnAtLocation(player.level(), stack);
            }
        }
    }

    /**
     * Whether a later start still has {@code player}'s Mole to tell them of, together with the pod that has their
     * parts: the hangar then says nothing of it, since to a pilot of a bigger pod it is a spare.
     */
    public static boolean speaksFor(MinecraftServer server, UUID player) {
        return StartData.get(server)
                .started()
                .filter(started -> started.isDue(player) || started.unfitted().contains(player))
                .isPresent();
    }

    /**
     * What a stage was started for: the first thing to do there, and the shaft's mouth.
     *
     * @param key the end of its {@code deepcharter.objective.late_start} line
     */
    public record Goal(String key, BlockPos mouth) {}

    /**
     * {@code player}'s goal, until they have reached it: past layer 2 no step of the handbook is open to say it. Never
     * throws.
     */
    public static Optional<Goal> goal(MinecraftServer server, UUID player) {
        return StartData.get(server)
                .started()
                .filter(started -> hasGoal(started, player))
                .flatMap(started -> started.shaft()
                        .map(mouth -> new Goal(
                                lacksProspector(started, player)
                                        ? "in_a_mole"
                                        : started.stage().getSerializedName(),
                                mouth)));
    }

    /** Whether {@code player}'s goal is a Prospector of their own, which others of their crew came with. */
    public static boolean lacksProspector(MinecraftServer server, UUID player) {
        return StartData.get(server)
                .started()
                .filter(started -> hasGoal(started, player) && lacksProspector(started, player))
                .isPresent();
    }

    private static boolean hasGoal(Started started, UUID player) {
        return started.stage().layer() > 2
                && started.number(player).isPresent()
                && !started.reached().contains(player);
    }

    private static boolean lacksProspector(Started started, UUID player) {
        return StageKits.rig(
                        started.stage(), started.crew(), started.number(player).orElseThrow())
                .chassis()
                .equals(Chassis.MOLE);
    }

    /** Notes who has driven a bigger pod than the Mole they came in, or been down past the shaft's foot. */
    private static void lookForGoals(MinecraftServer server, StartData data, Started started) {
        if (server.getPlayerList().getPlayers().stream().noneMatch(player -> hasGoal(started, player.getUUID()))) {
            return;
        }
        // The shaft ends over a crust, but at the bottom stage in the rock they came to mine.
        int through = StageShaft.foot(server.overworld(), started.stage())
                - (started.stage().bottom() ? 0 : CampaignBands.crustRows());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!hasGoal(started, player.getUUID())) {
                continue;
            }
            boolean reached = lacksProspector(started, player.getUUID())
                    ? player.getVehicle() instanceof PodEntity pod
                            && pod.getControllingPassenger() == player
                            && pod.chassis().tierCap() > Chassis.MOLE.tierCap()
                    : player.level() == server.overworld() && player.getBlockY() < through;
            if (reached) {
                data.reach(player.getUUID());
            }
        }
    }

    private static StageKits.Rig rigOf(StartData data, UUID player) {
        Started started = data.started().orElseThrow();
        return StageKits.rig(
                started.stage(), started.crew(), started.number(player).orElseThrow());
    }

    /** Records what {@code charter} has behind it at {@code stage}: messages, handbook steps and the first tow. */
    private static void passTo(MinecraftServer server, Started started, CharterId charter) {
        Stage stage = started.stage();
        StageKits.Kit kit = StageKits.of(stage, started.crew());
        int best = kit.pods().stream()
                .mapToInt(rig -> rig.chassis().tierCap())
                .max()
                .orElseThrow();
        List<Identifier> restored = Chassis.all().stream()
                .filter(chassis -> chassis.tierCap() <= best)
                .flatMap(chassis -> HangarTuning.DEFAULT.restoreCost(chassis).transmission().stream())
                .toList();
        TransmissionTriggers.passTo(server, charter, stage.layer(), stage.zone(), stage.bottom(), restored);
        boolean relayed = TransmissionData.get(server).progress(charter).fired().stream()
                .flatMap(id -> TransmissionCatalog.find(id).stream())
                .anyMatch(message -> message.framing() == Transmission.Framing.RELAY);
        HandbookProgress.passTo(
                server,
                charter,
                stage.layer(),
                stage.bottom(),
                kit.pods().stream().anyMatch(rig -> rig.parts().containsKey(ComponentTrack.LISTENER)),
                relayed);
        TowJob.alreadyDone(server, charter);
        if (stage.layer() > Undertow.LAYER) {
            // Their Hauler took the Lymphium it guards. Else their first drilling of the crust would wake it.
            Undertow.alreadyDriven(server, charter);
        }
    }

    /** Everybody's charter: one who signed on at the road head before the command keeps theirs. Empty before any. */
    private static Optional<CharterId> charterOf(MinecraftServer server, Started started) {
        return started.charter()
                .or(() -> Charters.allOrThrow(server).stream().findFirst().map(Charter::id));
    }

    /** Why {@code player} could not be signed on if they came to town now. */
    private static Optional<CharterRefusal> refusalOf(MinecraftServer server, Started started, UUID player) {
        Optional<Charter> charter = charterOf(server, started).flatMap(id -> Charters.readableFind(server, id));
        if (charter.isEmpty() || Charters.readableCharterOf(server, player).isPresent()) {
            return Optional.empty();
        }
        if (charter.get().dormant()) {
            return Optional.of(CharterRefusal.CHARTER_DORMANT);
        }
        boolean appliedElsewhere = Charters.allOrThrow(server).stream()
                .anyMatch(other -> !other.id().equals(charter.get().id())
                        && other.applications().contains(player));
        return appliedElsewhere ? Optional.of(CharterRefusal.ALREADY_APPLIED) : Optional.empty();
    }

    /** Leaves {@code player} without a share of the stage, where they are, and says why. Nothing more is tried. */
    private static void giveUp(StartData data, ServerPlayer player, CharterRefusal refusal) {
        DeepCharter.LOGGER.warn("Later start: player {} could not be signed on: {}", player.getUUID(), refusal);
        // A dormant charter has a next step of its own, so it is a whole line and not a reason put into one.
        giveUp(
                data,
                player,
                refusal == CharterRefusal.CHARTER_DORMANT
                        ? Component.translatable("deepcharter.start.refused_dormant")
                        : Component.translatable("deepcharter.start.refused", refusal.message()));
    }

    private static void giveUp(StartData data, ServerPlayer player, Component line) {
        data.refuse(player.getUUID());
        player.sendSystemMessage(line);
    }

    /** Signs {@code player} on to {@code charter}, which the first of them founds, or answers why not. */
    private static Optional<CharterRefusal> join(MinecraftServer server, ServerPlayer player, CharterId charter) {
        UUID id = player.getUUID();
        Optional<Charter> found = Charters.readableFind(server, charter);
        if (found.isEmpty()) {
            return Charters.found(server, id, CHARTER_NAME, charter);
        }
        if (Charters.readableCharterOf(server, id).isPresent()) {
            return Optional.empty();
        }
        if (!found.get().applications().contains(id)) {
            Optional<CharterRefusal> refusal = Charters.signOn(server, id, charter);
            if (refusal.isPresent() || found.get().open()) {
                return refusal;
            }
        }
        return Charters.approve(server, found.get().director().orElseThrow(), id);
    }

    private static void requireDone(Optional<CharterRefusal> refusal) {
        if (refusal.isPresent()) {
            throw new IllegalStateException("a later start was refused: " + refusal.get());
        }
    }

    private static void wear(ServerPlayer player, SuitTracks suit) {
        player.setAttached(SuitRegistry.TRACKS, Versioned.of(suit));
        Versioned.modifyOrThrow(
                player, SuitRegistry.SUIT, state -> state.withReserve(suit.capacity(SuitTuning.DEFAULT)));
    }

    /**
     * Puts {@code id}'s kit on the Mole the hangar has issued them, or on the bigger pod they have by now, which is put
     * in the bay beside that Mole. It is handed out as a new Mole is, whole and with one full tank. Waits, changing
     * nothing, until they are online with a Mole and there is room.
     */
    private static void fitOut(MinecraftServer server, StartData data, UUID id) {
        Started started = data.started().orElseThrow();
        CharterId charter = started.charter().orElseThrow();
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        Optional<PodEntity> mole = Hangar.moleOf(server, id);
        if (player == null || mole.isEmpty()) {
            return;
        }
        if (Charters.readableCharterOf(server, id)
                .filter(on -> on.id().equals(charter))
                .isEmpty()) {
            // They left it for another: its parts would not work there.
            data.fitted(id);
            return;
        }
        StageKits.Rig rig = rigOf(data, id);
        if (rig.chassis().equals(Chassis.MOLE)) {
            fit(server, mole.get(), rig, charter);
            data.fitted(id);
            ArrivalLines.tell(player, started, mole.get(), Optional.empty(), true);
            return;
        }
        ServerLevel level = server.overworld();
        // A pod that stands on either is seen only where entities tick.
        Optional<BlockPos> bay = Colony.anchor(server, ColonyAnchor.HANGAR)
                .filter(at -> level.isPositionEntityTicking(at) && level.isPositionEntityTicking(at.east(APRON_EAST)));
        if (bay.isEmpty()) {
            return;
        }
        Optional<Vec3> slot = slot(level, bay.get(), rig.chassis());
        if (slot.isEmpty()) {
            if (NO_ROOM.add(id)) {
                player.sendSystemMessage(Component.translatable(
                        Hangar.bayFullKey("deepcharter.start.bay_full", level, bay.get(), rig.chassis()),
                        Component.translatable(
                                "deepcharter.chassis." + rig.chassis().id())));
            }
            return;
        }
        // Whole before it is in the world: a failure on the way leaves no pod behind, and the next try makes one.
        PodEntity pod = Pods.spawn(
                        level,
                        PodRegistry.typeOf(rig.chassis()),
                        EntitySpawnReason.TRIGGERED,
                        PodReason.SPAWNED,
                        made -> {
                            made.setPos(slot.get());
                            PodComponents.register(made, charter);
                            fit(server, made, rig, charter);
                        })
                .orElseThrow(() -> new IllegalStateException(
                        "the world refused a " + rig.chassis().id()));
        ObjectiveMemory.practised(player, Optional.of(mole.get().getUUID()));
        data.fitted(id);
        // A crew in a Hauler came down in the Badger before it (#2550), so it has had one too.
        if (rig.chassis().equals(Chassis.BADGER) || rig.chassis().equals(Chassis.HAULER)) {
            data.setBadger();
        }
        boolean inBay = pod.getX() < bay.get().getX() + APRON_EAST / 2.0;
        ArrivalLines.tell(player, started, pod, mole, inBay);
    }

    static void fit(MinecraftServer server, PodEntity pod, StageKits.Rig rig, CharterId charter) {
        rig.parts()
                .forEach(
                        (track, tier) -> PodComponents.install(pod, ComponentItems.mint(server, track, tier, charter)));
        pod.setHull(pod.maxHull());
        PodFuel.fillTank(pod);
    }

    /**
     * Where a pod of {@code chassis} goes: in the bay while that leaves room for the next player's Mole, else before
     * its door. Empty when neither has room.
     */
    private static Optional<Vec3> slot(ServerLevel level, BlockPos bay, Chassis chassis) {
        Predicate<Vec3> free = at -> nobodyIn(level, chassis, at);
        return Hangar.freeSlotBesideAMole(level, bay, chassis, free)
                .or(() -> Hangar.freeSlot(level, bay.east(APRON_EAST), chassis, free));
    }

    private static boolean nobodyIn(ServerLevel level, Chassis chassis, Vec3 at) {
        AABB box = PodRegistry.typeOf(chassis).getDimensions().makeBoundingBox(at);
        return level.players().stream()
                .noneMatch(player -> player.getBoundingBox().intersects(box));
    }

    /** Digs on, a few slabs a tick, where the chunks are loaded; else asks for the next one. */
    private static void dig(MinecraftServer server, StartData data, Started started) {
        if (started.charter().isEmpty() || started.isDug()) {
            return;
        }
        ServerLevel level = server.overworld();
        StageKits.Kit kit = StageKits.of(started.stage(), started.crew());
        Optional<BlockPos> mouth = started.shaft().or(() -> chooseMouth(server, level, started.stage(), kit));
        if (mouth.isEmpty()) {
            return;
        }
        if (started.shaft().isEmpty()) {
            data.setShaft(mouth.get());
        }
        List<StageShaft.Step> steps = StageShaft.plan(level, started.stage(), kit, mouth.get());
        int dug = started.dug();
        for (int slab = 0; slab < SLABS_PER_TICK; slab++) {
            Optional<StageShaft.Place> place = StageShaft.placeOf(steps, dug);
            if (place.isEmpty()) {
                data.setDug(Started.ALL_DUG);
                return;
            }
            StageShaft.Step step = place.get().step();
            BlockPos at = step.at(place.get().slab());
            if (!loaded(level, at) || crowded(level, mouth.get(), at)) {
                break;
            }
            switch (step) {
                case StageShaft.Step.Cut cut ->
                    StageShaft.dig(level, cut, place.get().slab())
                            .ifPresent(built -> tell(server, "blocked", built.toShortString()));
                case StageShaft.Step.Rim rim -> StageShaft.pave(level, rim);
                case StageShaft.Step.Hall hall -> {
                    CharterId charter = started.charter().get();
                    if (OutpostBuilder.place(level, charter, hall.floor())) {
                        StageShaft.patch(level, charter, hall);
                    } else {
                        tell(server, "outpost", hall.floor().toShortString());
                    }
                }
            }
            dug++;
        }
        if (dug != started.dug()) {
            data.setDug(dug);
        }
    }

    /** The first place on the dig ground whose shafts meet nothing built; the middle when none is so. */
    private static Optional<BlockPos> chooseMouth(
            MinecraftServer server, ServerLevel level, Stage stage, StageKits.Kit kit) {
        BlockPos middle = ObjectiveLines.digGround(server).orElseThrow();
        if (!loaded(level, middle)) {
            return Optional.empty();
        }
        for (int aside : new int[] {0, 3, -3}) {
            BlockPos mouth = middle.offset(aside, 0, 0);
            if (StageShaft.clear(level, StageShaft.plan(level, stage, kit, mouth))) {
                return Optional.of(mouth);
            }
        }
        return Optional.of(middle);
    }

    /**
     * Whether every chunk within a hall's reach of {@code pos} is loaded. One that is not is asked for, off the server
     * thread, with a ticket that lapses. One that fails is asked for again, and the operators are told.
     */
    private static boolean loaded(ServerLevel level, BlockPos pos) {
        for (ChunkPos chunk : ChunkPos.rangeClosed(
                        ChunkPos.containing(pos.offset(-REACH, 0, -REACH)),
                        ChunkPos.containing(pos.offset(REACH, 0, REACH)))
                .toList()) {
            if (LoadedBlocks.isLoaded(level, chunk.getMiddleBlockPosition(pos.getY()))) {
                continue;
            }
            if (asked.isEmpty()) {
                asked = Optional.of(chunk);
                var _ = level.getChunkSource()
                        .addTicketAndLoadWithRadius(TicketType.SPAWN_SEARCH, chunk, 1)
                        .whenCompleteAsync(
                                (done, failure) -> {
                                    asked = Optional.empty();
                                    if (failure != null) {
                                        failed(level.getServer(), "shafts", failure);
                                    }
                                },
                                level.getServer());
            }
            return false;
        }
        return true;
    }

    /** Whether somebody stands where the first rows of a shaft are about to go. */
    private static boolean crowded(ServerLevel level, BlockPos mouth, BlockPos at) {
        return at.getY() > mouth.getY() - MOUTH_ROWS
                && level.players().stream()
                        .anyMatch(player -> player.position().distanceTo(Vec3.atBottomCenterOf(at)) < MOUTH_CLEAR);
    }

    /** Runs {@code body}; a failure is told once for each {@code what}, and the next check tries again. */
    private static void guard(MinecraftServer server, String what, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException e) {
            failed(server, what, e);
        }
    }

    private static void failed(MinecraftServer server, String what, Throwable failure) {
        if (!FAILED.contains(what)) {
            DeepCharter.LOGGER.error("Later start: {} failed", what, failure);
        }
        tell(server, what);
    }

    /** Tells the operators online, and the log, once what is wrong with the start they asked for. */
    private static void tell(MinecraftServer server, String what, Object... args) {
        if (!FAILED.add(what)) {
            return;
        }
        Component line = Component.translatable("deepcharter.start.failed." + what, args);
        DeepCharter.LOGGER.warn("Later start: {} {}", what, List.of(args));
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (Commands.hasPermission(Commands.LEVEL_GAMEMASTERS).test(player.createCommandSourceStack())) {
                player.sendSystemMessage(line);
            }
        }
    }
}
