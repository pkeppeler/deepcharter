package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.DoorLines;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.economy.Income;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStores;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The first tow (#2204, ADR 0214): a paid job from the hangar, so a player tows once before they ever have to. A
 * charter that has drilled down to layer 1 is offered it. Taking it cuts one of the old shafts under the striped yard
 * ({@link TowJobSite}) and lays a wrecked Mole of the charter's at its foot. Bringing her to the hangar pays {@link
 * HangarTuning#jobBounty}, earns the Pay Office's fuse while that building is shut, and the Company takes the wreck.
 * Each charter gets the job once, with its first tug free.
 *
 * <p>Nothing here can go wrong for good: a wreck dropped on the way lies where it fell, still the charter's to hook; a
 * wreck that leaves the world some other way opens the job again; no other hangar action takes a job's wreck; a fuse
 * nobody could be handed is kept owed. Every listener is safe on a callback path: unreadable records are logged once
 * and skipped.
 */
public final class TowJob {
    public static final Identifier TAKE_JOB = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "take_tow_job");

    /** Blocks above or below the hangar's floor that a wreck counts as home. */
    private static final double HOME_HEIGHT = 6.0;
    /** Blocks from the hangar anchor within which a member is handed a fuse still owed. */
    private static final double HANDOVER_REACH = 16.0;
    /** Blocks from a wreck with nobody of its charter online within which a player keeps its shaft held. */
    private static final double HELD_BY_A_VISITOR = 64.0;
    /** Rows of a shaft cut each tick: a whole shaft in under two seconds. */
    private static final int ROWS_PER_TICK = 6;

    /** Blocks from where it was laid within which a wreck counts as untouched. */
    private static final double UNMOVED = 3.0;

    private static final int LOOK_TICKS = 10;
    /** Ticks after a tug docks before the job of a wreck it brought pays, so its lines do not print over the tug's. */
    private static final int AFTER_DOCK_TICKS = 60;

    /** Those told that their pack had no room for the fuse. */
    private static final Set<UUID> NO_ROOM = new HashSet<>();
    /** The game time each pod was last let go by a docking tug. */
    private static final Map<PodEntity, Long> DOCKED_AT = new WeakHashMap<>();

    /** The next row to cut of each shaft being cut, by its spot. */
    private static final Map<Integer, Integer> CUTTING = new HashMap<>();
    /** The shafts whose cut waits for somebody to get out of them. */
    private static final Set<Integer> WAITING = new HashSet<>();
    /** The slowest tick of each shaft being cut, in milliseconds, for the log. */
    private static final Map<Integer, Float> SLOWEST_CUT = new HashMap<>();

    private static final Identifier BEFORE_WRECKS =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tow_job_before_wrecks");

    private TowJob() {}

    /** Records {@code charter}'s first tow as done and paid, its fuse handed over, for a world started late (#2345). */
    public static void alreadyDone(MinecraftServer server, CharterId charter) {
        TowJobData.readable(server)
                .ifPresent(
                        data -> data.put(data.ofOrNone(charter).finished(false).withAnnounced()));
    }

    static void register() {
        PodEvents.AFTER_TICK.register(TowJob::afterTick);
        ServerTickEvents.END_SERVER_TICK.register(TowJob::tick);
        ServerEntityEvents.ENTITY_UNLOAD.register(TowJob::onUnload);
        WreckEvents.RESTORED.register(TowJob::onRestored);
        // Ahead of the wreck's own salvage, which would answer that the hold is empty.
        UseEntityCallback.EVENT.addPhaseOrdering(BEFORE_WRECKS, Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.register(BEFORE_WRECKS, TowJob::onUse);
        DoorLines.register(Building.PAY_OFFICE, TowJob::doorLine);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            DOCKED_AT.clear();
            forgetCutting();
            NO_ROOM.clear();
        });
    }

    /** Forgets how far each shaft being cut has got, as a restart does: the claims are saved, the progress is not. */
    // test-seam: a GameTest cannot restart the server half way through a cut
    public static void forgetCutting() {
        CUTTING.clear();
        WAITING.clear();
        SLOWEST_CUT.clear();
    }

    /** A tug has just docked and let go {@code brought}, the pods it towed home. */
    static void tugDocked(MinecraftServer server, List<PodEntity> brought) {
        long now = server.overworld().getGameTime();
        brought.forEach(pod -> DOCKED_AT.put(pod, now));
    }

    // The tug's own lines have had time to be read, if a tug brought this wreck.
    private static boolean tugLinesRead(MinecraftServer server, PodEntity wreck) {
        Long at = DOCKED_AT.get(wreck);
        return at == null || server.overworld().getGameTime() - at >= AFTER_DOCK_TICKS;
    }

    /** True when {@code charter} has drilled down to layer 1, so the console offers it the job. */
    private static boolean reachedLayerOne(Charter charter, TowJobSite.Ground ground) {
        return charter.deepestPoint() >= Depth.of(ground.level(), ground.bandTop());
    }

    /** Where {@code charter} stands, for the console's screen. Never throws. */
    static HangarView.Job view(MinecraftServer server, Charter charter) {
        Optional<TowJobData> data = TowJobData.readable(server);
        Optional<TowJobSite.Ground> ground = TowJobSite.layerOne(server);
        if (data.isEmpty() || ground.isEmpty()) {
            return HangarView.Job.NONE;
        }
        TowJobData.Job job = data.get().ofOrNone(charter.id());
        boolean held = job.spot().isPresent();
        if (job.done() || (!held && !reachedLayerOne(charter, ground.get()))) {
            return HangarView.Job.NONE;
        }
        int depth = Depth.of(ground.get().level(), ground.get().bandTop() - HangarTuning.DEFAULT.jobRowsDown());
        boolean fuse = FuseFinds.isDue(server, Building.PAY_OFFICE);
        HangarView.JobState state = !held
                ? HangarView.JobState.OFFERED
                : WAITING.contains(job.spot().orElseThrow())
                        ? HangarView.JobState.CLEARING
                        : job.wreck()
                                        .flatMap(id -> Hangar.podOf(server, id))
                                        .filter(PodTowing::isTowed)
                                        .isPresent()
                                ? HangarView.JobState.HOOKED
                                : HangarView.JobState.TAKEN;
        return new HangarView.Job(state, depth, job.owesTug(), fuse);
    }

    /** The wreck of {@code charter}'s tow job, done or not. Never throws. */
    public static Optional<UUID> jobWreck(MinecraftServer server, CharterId charter) {
        return TowJobData.readable(server).flatMap(data -> data.of(charter)).flatMap(TowJobData.Job::wreck);
    }

    /** True while {@code charter} holds the job and has not had its free tug. */
    public static boolean owesTug(MinecraftServer server, CharterId charter) {
        return TowJobData.readable(server)
                .flatMap(data -> data.of(charter))
                .filter(TowJobData.Job::owesTug)
                .isPresent();
    }

    /** True when a press of the job's button would take it now: it is on offer and a shaft can be had. */
    static boolean takeable(MinecraftServer server, Charter charter) {
        return offeredTo(server, charter)
                && TowJobData.readable(server)
                        .filter(data -> freeSite(server, data).isPresent()
                                || data.all().stream().anyMatch(job -> releasable(server, job)))
                        .isPresent();
    }

    /** True while {@code charter} has the job on offer and has not taken it. */
    private static boolean offeredTo(MinecraftServer server, Charter charter) {
        return view(server, charter).state() == HangarView.JobState.OFFERED;
    }

    /** True while {@code tug} is the free one of a job still open. */
    static boolean isJobTug(MinecraftServer server, UUID tug) {
        return TowJobData.readable(server)
                .filter(data -> data.all().stream()
                        .anyMatch(job ->
                                !job.done() && job.freeTug().filter(tug::equals).isPresent()))
                .isPresent();
    }

    static void useFreeTug(MinecraftServer server, CharterId charter, UUID tug) {
        TowJobData.readable(server).ifPresent(data -> data.of(charter).ifPresent(job -> data.put(job.withTug(tug))));
    }

    /**
     * {@code tug} is docking with nothing in tow. When it is a job's free one and its tow cable is in its hold, or in
     * the pack of one of its {@code riders}, that cable goes with it and the next tug is free again: true. Without a
     * cable it is used up as any tug, so that a docked free tug never leaves a cable to keep.
     */
    static boolean returnTug(MinecraftServer server, PodEntity tug, List<Entity> riders) {
        Optional<TowJobData> data = TowJobData.readable(server);
        Optional<TowJobData.Job> job = data.flatMap(found -> found.all().stream()
                .filter(held -> !held.done()
                        && held.freeTug().filter(tug.getUUID()::equals).isPresent())
                .findFirst());
        if (job.isEmpty() || !(takeCableFromHold(tug) || takeCableFromRider(riders))) {
            return false;
        }
        data.orElseThrow().put(job.get().withTugBack());
        return true;
    }

    private static boolean takeCableFromHold(PodEntity tug) {
        return tug.cargo().isReadable() && tug.cargo().takeOne(tug, HoldReason.GEAR, PodRegistry.TOW_CABLE);
    }

    private static boolean takeCableFromRider(List<Entity> riders) {
        for (Entity rider : riders) {
            if (rider instanceof ServerPlayer player) {
                Inventory pack = player.getInventory();
                for (int slot = 0; slot < pack.getContainerSize(); slot++) {
                    if (pack.getItem(slot).is(PodRegistry.TOW_CABLE)) {
                        pack.removeItem(slot, 1);
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // A free tug that tows anything but the job's wreck has been used: docking it empty then gives none back.
    private static void spendTugOnOtherWrecks(PodEntity tug) {
        if (!(tug.level() instanceof ServerLevel level)) {
            return;
        }
        TowJobData.readable(level.getServer())
                .ifPresent(data -> data.all().stream()
                        .filter(job ->
                                job.freeTug().filter(tug.getUUID()::equals).isPresent())
                        .filter(job -> PodTowing.towed(tug).stream()
                                .anyMatch(towed -> job.wreck()
                                        .filter(towed.getUUID()::equals)
                                        .isEmpty()))
                        .findFirst()
                        .ifPresent(job -> data.put(job.withFreeTugSpent())));
    }

    /** True when {@code entity} is in the old shaft of {@code site}, below the yard. */
    static boolean isDownShaft(TowJobSite site, Entity entity) {
        return entity.level() == site.level()
                && Math.abs(entity.getX() - (site.floor().getX() + 0.5)) <= TowJobSite.CHAMBER_HALF_EAST + 1
                && Math.abs(entity.getZ() - (site.floor().getZ() + 0.5)) <= TowJobSite.CHAMBER_HALF_SOUTH + 1
                && entity.getY() >= site.bottom()
                && entity.getY() < site.mouth().getY() - 1;
    }

    /** True for the wreck of an open job, which no other hangar action may take. */
    static boolean holds(MinecraftServer server, UUID pod) {
        return TowJobData.readable(server).flatMap(data -> data.holding(pod)).isPresent();
    }

    /** Takes the job for the presser's charter: claims a shaft, which is cut over the next ticks if it is not. */
    static Optional<Component> take(TerminalAction.Context context) {
        MinecraftServer server = context.server();
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        Optional<TowJobData> data = TowJobData.readable(server);
        if (data.isEmpty()) {
            return refuse("unreadable");
        }
        TowJobData.Job job = data.get().ofOrNone(charter.id());
        if (job.done()) {
            return refuse("job_done");
        }
        if (job.spot().isPresent()) {
            return refuse("job_taken");
        }
        Optional<TowJobSite.Ground> ground = TowJobSite.layerOne(server);
        if (ground.isEmpty()) {
            return refuse("job_no_site");
        }
        if (!reachedLayerOne(charter, ground.get())) {
            return refuse("job_not_yet");
        }
        if (!Serials.get(server).isReadable()) {
            return refuse("serials_unreadable");
        }
        Optional<TowJobSite> site = freeSite(server, data.get());
        if (site.isEmpty() && release(server, data.get())) {
            site = freeSite(server, data.get());
        }
        if (site.isEmpty()) {
            return refuse("job_crowded");
        }
        data.get().put(job.claiming(site.get().spot(), context.player().getUUID()));
        tellCharter(
                server,
                charter,
                Component.translatable(
                        "deepcharter.hangar.job.taken",
                        Depth.of(site.get().level(), site.get().floor().getY())));
        return Optional.empty();
    }

    /** A shaft nobody holds: one already cut with room for a wreck, else one whose ground is clear to cut. */
    private static Optional<TowJobSite> freeSite(MinecraftServer server, TowJobData data) {
        List<TowJobSite> free = TowJobSite.all(server).stream()
                .filter(site -> data.claimant(site.spot()).isEmpty())
                .toList();
        return free.stream()
                .filter(site -> data.isCut(site.spot()) && roomForWreck(site))
                .findFirst()
                .or(() -> free.stream()
                        .filter(site -> !data.isCut(site.spot()) && site.ticking() && site.clear())
                        .findFirst());
    }

    private static boolean roomForWreck(TowJobSite site) {
        AABB box = PodRegistry.typeOf(Chassis.MOLE).getDimensions().makeBoundingBox(site.wreckPos());
        // entity-query: a shaft's foot is in the chunks round the player at the console, which tick
        return site.level().noCollision(box)
                && site.level().getEntitiesOfClass(PodEntity.class, box).isEmpty();
    }

    /**
     * With every shaft taken: lets go of one held by a charter with nobody online whose wreck is untouched. Its wreck
     * goes and that charter is offered the job again. True when one was let go.
     */
    private static boolean release(MinecraftServer server, TowJobData data) {
        Optional<TowJobData.Job> job =
                data.all().stream().filter(held -> releasable(server, held)).findFirst();
        job.ifPresent(held -> {
            Optional<PodEntity> wreck = held.wreck().flatMap(id -> Hangar.podOf(server, id));
            data.put(held.reopened());
            wreck.ifPresent(found -> Pods.remove(found, PodReason.TAKEN_BACK));
        });
        return job.isPresent();
    }

    private static boolean releasable(MinecraftServer server, TowJobData.Job job) {
        Optional<PodEntity> wreck = job.wreck().flatMap(id -> Hangar.podOf(server, id));
        Optional<Charter> holder = Charters.readableFind(server, job.charter());
        return wreck.isPresent()
                && holder.filter(charter -> online(server, charter).findAny().isPresent())
                        .isEmpty()
                && untouched(server, job, wreck.get());
    }

    // Where it was laid, with nothing put in or fitted to it, on no cable and with no player near.
    private static boolean untouched(MinecraftServer server, TowJobData.Job job, PodEntity wreck) {
        return job.spot()
                        .flatMap(spot -> TowJobSite.of(server, spot))
                        .filter(site -> wreck.level() == site.level()
                                && wreck.position().distanceTo(site.wreckPos()) <= UNMOVED)
                        .isPresent()
                // Nothing in any store, so letting her go destroys nothing.
                && PodStores.isEmpty(wreck)
                // Parts that cannot be read count as fitted.
                && Versioned.readable(wreck, PodComponents.STATE)
                        .filter(state -> state.parts().isEmpty())
                        .isPresent()
                && PodTowing.tower(wreck).isEmpty()
                && !wreck.level().hasNearbyAlivePlayer(wreck.getX(), wreck.getY(), wreck.getZ(), HELD_BY_A_VISITOR);
    }

    private static Optional<Component> refuse(String reason) {
        return Optional.of(Component.translatable("deepcharter.hangar.refusal." + reason));
    }

    private static void tick(MinecraftServer server) {
        Optional<TowJobData> data = TowJobData.readable(server);
        if (data.isEmpty()) {
            return;
        }
        if (server.getTickCount() % LOOK_TICKS == 0) {
            announce(server, data.get());
        }
        for (TowJobData.Job job : data.get().all()) {
            if (job.spot().isPresent() && job.wreck().isEmpty()) {
                dig(server, data.get(), job);
            } else if (job.fuseOwed() && server.getTickCount() % LOOK_TICKS == 0) {
                handOwedFuse(server, data.get(), job);
            }
        }
    }

    /** Cuts some rows of the job's shaft, and lays its wreck once it is cut. */
    private static void dig(MinecraftServer server, TowJobData data, TowJobData.Job job) {
        int spot = job.spot().orElseThrow();
        Optional<TowJobSite> found = TowJobSite.of(server, spot);
        if (found.isEmpty()) {
            return;
        }
        TowJobSite site = found.get();
        if (!site.ticking()) {
            return;
        }
        if (!data.isCut(spot)) {
            long began = System.nanoTime();
            Integer next = CUTTING.get(spot);
            if (next == null) {
                // Before the first row, and again after a restart: nobody anywhere down the column.
                if (site.occupied()) {
                    WAITING.add(spot);
                    return;
                }
                site.cutMouth();
                next = site.mouth().getY();
            }
            int y = next;
            boolean waiting = false;
            for (int row = 0; row < ROWS_PER_TICK && y >= site.bottom() && !waiting; row++) {
                waiting = site.occupied(y);
                if (!waiting) {
                    site.cutRow(y--);
                }
            }
            if (waiting) {
                WAITING.add(spot);
            } else {
                WAITING.remove(spot);
            }
            float millis = (System.nanoTime() - began) / 1e6f;
            SLOWEST_CUT.merge(spot, millis, Math::max);
            if (y >= site.bottom()) {
                CUTTING.put(spot, y);
                return;
            }
            DeepCharter.LOGGER.info(
                    "Cut the old shaft {}: the slowest tick took {} ms", spot, SLOWEST_CUT.remove(spot));
            CUTTING.remove(spot);
            site.sign();
            data.markCut(spot);
        }
        WAITING.remove(spot);
        lay(server, data, job, site);
    }

    // Each charter is told once, when the job is first on offer to it.
    private static void announce(MinecraftServer server, TowJobData data) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
            if (charter.isEmpty()) {
                continue;
            }
            TowJobData.Job job = data.ofOrNone(charter.get().id());
            if (!job.announced() && offeredTo(server, charter.get())) {
                data.put(job.withAnnounced());
                tellCharter(
                        server,
                        charter.get(),
                        Component.translatable("deepcharter.hangar.job.offer", Money.format(HangarPrices.towJob())));
            }
        }
    }

    private static void lay(MinecraftServer server, TowJobData data, TowJobData.Job job, TowJobSite site) {
        Optional<Charter> charter = Charters.readableFind(server, job.charter());
        if (charter.isEmpty() || !Serials.get(server).isReadable()) {
            return;
        }
        if (!roomForWreck(site)) {
            data.put(job.reopened());
            tellCharter(server, charter.get(), Component.translatable("deepcharter.hangar.refusal.job_crowded"));
            return;
        }
        Optional<PodEntity> wreck =
                Pods.spawn(site.level(), PodRegistry.POD, EntitySpawnReason.TRIGGERED, PodReason.FOUND, made -> {
                    made.setPos(site.wreckPos());
                    made.setHull(0f);
                    PodComponents.register(made, job.charter());
                    // Recorded before it is added, so that its load already finds the job.
                    data.put(job.laid(made.getUUID()));
                });
        if (wreck.isEmpty()) {
            data.put(job.reopened());
            tellCharter(server, charter.get(), Component.translatable("deepcharter.hangar.refusal.pod_failed"));
        }
    }

    /** The job's wreck, if {@code pod} is one: cheap for every other pod. */
    private static Optional<TowJobData.Job> jobOf(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level) || !Wrecks.isWreck(pod)) {
            return Optional.empty();
        }
        return TowJobData.readable(level.getServer()).flatMap(data -> data.holding(pod.getUUID()));
    }

    private static void afterTick(PodEntity pod) {
        if (pod.tickCount % LOOK_TICKS != 0 || pod.isRemoved()) {
            return;
        }
        if (pod.chassis().isTug()) {
            spendTugOnOtherWrecks(pod);
        }
        Optional<TowJobData.Job> job = jobOf(pod);
        if (job.isEmpty()) {
            return;
        }
        ServerLevel level = (ServerLevel) pod.level();
        MinecraftServer server = level.getServer();
        Optional<Charter> charter = Charters.readableFind(server, job.get().charter());
        if (charter.isEmpty()) {
            return;
        }
        if (isHome(server, pod) && tugLinesRead(server, pod)) {
            deliver(server, charter.get(), job.get(), pod);
        }
    }

    /**
     * True when the wreck is in the hangar's bay: on no cable within reach of where a docking tug lets one go, or on
     * the cable of a working pod that has landed in it. A tug's wreck waits for the tug to dock. A cable whose tower is
     * gone is no cable.
     */
    static boolean isHome(MinecraftServer server, PodEntity wreck) {
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (anchor.isEmpty() || wreck.level() != server.overworld()) {
            return false;
        }
        Vec3 bay = Vec3.atBottomCenterOf(anchor.get());
        Optional<PodEntity> tower = PodTowing.tower(wreck);
        if (tower.isPresent()) {
            PodEntity pod = tower.get();
            return !pod.chassis().isTug()
                    && pod.onGround()
                    && flatDistance(pod.position(), bay) <= HangarTuning.DEFAULT.bayRadius() + 1.5
                    && Math.abs(pod.getY() - bay.y) <= HOME_HEIGHT;
        }
        return flatDistance(wreck.position(), bay) <= Hangar.farthestDockedWreck()
                && Math.abs(wreck.getY() - bay.y) <= HOME_HEIGHT;
    }

    private static double flatDistance(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    /** Which line the Pay Office's shut door says to {@code player}: it never points at a finished job. */
    private static String doorLine(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        String shut = Building.PAY_OFFICE.doorLineKey();
        Optional<TowJobData> data = TowJobData.readable(server);
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        Optional<TowJobSite.Ground> ground = TowJobSite.layerOne(server);
        if (!FuseFinds.isDue(server, Building.PAY_OFFICE)) {
            return Building.PAY_OFFICE.soldLineKey();
        }
        if (data.isEmpty() || charter.isEmpty() || ground.isEmpty()) {
            return shut;
        }
        Optional<TowJobData.Job> job = data.get().of(charter.get().id());
        if (job.filter(TowJobData.Job::done).isPresent()) {
            return job.orElseThrow().fuseOwed() ? shut + ".owed" : shut + ".deeper";
        }
        if (job.flatMap(TowJobData.Job::spot).isPresent()) {
            return shut + ".taken";
        }
        return reachedLayerOne(charter.get(), ground.get()) ? shut + ".job" : shut + ".reach";
    }

    private static void deliver(MinecraftServer server, Charter charter, TowJobData.Job job, PodEntity wreck) {
        Optional<TowJobData> data = TowJobData.readable(server);
        if (data.isEmpty()) {
            return;
        }
        Income bounty = HangarPrices.TOW_JOB.income();
        Optional<CharterRefusal> refused = Charters.sell(server, charter.id(), bounty);
        if (refused.isPresent()) {
            DeepCharter.LOGGER.error("The tow job's pay for charter {} was refused: {}", charter.id(), refused.get());
            return;
        }
        // Done before the wreck goes, so its going does not open the job again.
        TowJobData.Job finished = job.finished(FuseFinds.isDue(server, Building.PAY_OFFICE));
        data.get().put(finished);
        if (PodTowing.isTowed(wreck)) {
            PodTowing.detach(wreck);
        }
        // Anything a player stowed in her on the way is theirs, not the Company's.
        for (ItemStack stowed : PodStores.takeAll(wreck, HoldReason.TAKEN_BACK)) {
            wreck.spawnAtLocation((ServerLevel) wreck.level(), stowed);
        }
        PodComponents.dropParts(wreck);
        Pods.remove(wreck, PodReason.TAKEN_BACK);
        tellCharter(
                server, charter, Component.translatable("deepcharter.hangar.job.paid", Money.format(bounty.dollars())));
        online(server, charter).forEach(member -> SoundPackets.playTo(member, DeepSound.UI_SALE));
        if (finished.fuseOwed()) {
            handOwedFuse(server, data.get(), finished);
        }
    }

    /** Hands a fuse still owed to a member who is in or by the hangar. */
    private static void handOwedFuse(MinecraftServer server, TowJobData data, TowJobData.Job job) {
        Optional<Charter> charter = Charters.readableFind(server, job.charter());
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (charter.isEmpty() || anchor.isEmpty()) {
            return;
        }
        Vec3 bay = Vec3.atBottomCenterOf(anchor.get());
        online(server, charter.get())
                .filter(player -> player.isAlive()
                        && !player.isSpectator()
                        && player.level() == server.overworld()
                        && player.position().distanceTo(bay) <= HANDOVER_REACH)
                .findFirst()
                .ifPresent(player -> handFuse(server, data, job, player));
    }

    /** Hands the fuse the job earned, unless it has turned up some other way. A full pack keeps it owed. */
    private static void handFuse(MinecraftServer server, TowJobData data, TowJobData.Job job, ServerPlayer player) {
        if (!FuseFinds.isDue(server, Building.PAY_OFFICE)) {
            data.put(job.withFuseHanded());
            return;
        }
        if (!FuseFinds.collect(player, Building.PAY_OFFICE)) {
            // Said once, not at every look while they stand in the hangar with a full pack.
            if (NO_ROOM.add(player.getUUID())) {
                player.sendOverlayMessage(Component.translatable("message.deepcharter.fuse.no_room"));
            }
            return;
        }
        NO_ROOM.remove(player.getUUID());
        data.put(job.withFuseHanded());
    }

    /** A job's wreck that leaves the world other than through the hangar's delivery opens the job again. */
    private static void onUnload(Entity entity, ServerLevel level) {
        Entity.RemovalReason reason = entity.getRemovalReason();
        if (entity instanceof PodEntity pod
                && (reason == Entity.RemovalReason.KILLED || reason == Entity.RemovalReason.DISCARDED)) {
            reopen(level.getServer(), pod.getUUID());
        }
    }

    private static void onRestored(PodEntity pod) {
        if (pod.level() instanceof ServerLevel level) {
            reopen(level.getServer(), pod.getUUID());
        }
    }

    private static void reopen(MinecraftServer server, UUID wreck) {
        TowJobData.readable(server).ifPresent(data -> data.holding(wreck).ifPresent(job -> data.put(job.reopened())));
    }

    /** A job's wreck has nothing to salvage: using it without the cable says what it is for. */
    private static InteractionResult onUse(
            Player player, Level level, InteractionHand hand, Entity entity, EntityHitResult hit) {
        if (!(entity instanceof PodEntity pod)
                || hand != InteractionHand.MAIN_HAND
                || player.isSecondaryUseActive()
                || player.isSpectator()
                || player.getMainHandItem().is(PodRegistry.TOW_CABLE)
                || player.getOffhandItem().is(PodRegistry.TOW_CABLE)
                || jobOf(pod).isEmpty()) {
            return InteractionResult.PASS;
        }
        if (player instanceof ServerPlayer person) {
            boolean fuse = FuseFinds.isDue(person.level().getServer(), Building.PAY_OFFICE);
            person.sendSystemMessage(Component.translatable(
                    fuse ? "deepcharter.hangar.job.sealed" : "deepcharter.hangar.job.sealed_no_fuse"));
        }
        return InteractionResult.SUCCESS;
    }

    private static Stream<ServerPlayer> online(MinecraftServer server, Charter charter) {
        return charter.roster().stream().map(server.getPlayerList()::getPlayer).filter(Objects::nonNull);
    }

    private static void tellCharter(MinecraftServer server, Charter charter, Component line) {
        online(server, charter).forEach(player -> player.sendSystemMessage(line));
    }
}
