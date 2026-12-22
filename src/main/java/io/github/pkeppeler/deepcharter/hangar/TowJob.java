package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The first tow (#2204, ADR 0214): a paid job from the hangar, so a player tows once before they ever have to. Taking
 * it lays a wrecked Mole of the charter's in the chamber under the dig yard ({@link TowJobSite}). Bringing it to the
 * hangar pays {@link HangarTuning#jobBounty}, gives up the Pay Office's fuse while that building is shut, and the
 * Company takes the wreck away. Each charter gets the job once, with its first tug free.
 *
 * <p>Nothing here can go wrong for good: a wreck dropped on the way lies where it fell, still the charter's to hook; a
 * wreck that leaves the world in any way but the hangar (scrapped, destroyed, restored) opens the job again. Every
 * listener is safe on a callback path: unreadable records are logged once and skipped.
 */
public final class TowJob {
    public static final Identifier TAKE_JOB = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "take_tow_job");

    /** Blocks from the wreck at which a member of its charter is told how to tow it. */
    private static final double NEAR = 8.0;
    /** Blocks from the wreck within which a member is told that it is on the cable. */
    private static final double HOOK_EARSHOT = 24.0;
    /** Blocks above or below the hangar's floor that a wreck counts as home. */
    private static final double HOME_HEIGHT = 6.0;

    private static final int LOOK_TICKS = 10;

    /** What a player has been told of the job since the server started: each line once. */
    private enum Lesson {
        TUG,
        HOOK,
        CLIMB
    }

    private record Told(UUID player, Lesson lesson) {}

    private static final Set<Told> TOLD = new HashSet<>();

    private static final Identifier BEFORE_WRECKS =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "tow_job_before_wrecks");

    private TowJob() {}

    static void register() {
        PodEvents.AFTER_TICK.register(TowJob::afterTick);
        ServerEntityEvents.ENTITY_UNLOAD.register(TowJob::onUnload);
        WreckEvents.RESTORED.register(TowJob::onRestored);
        // Ahead of the wreck's own salvage, which would answer that the hold is empty.
        UseEntityCallback.EVENT.addPhaseOrdering(BEFORE_WRECKS, Event.DEFAULT_PHASE);
        UseEntityCallback.EVENT.register(BEFORE_WRECKS, TowJob::onUse);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> TOLD.clear());
    }

    /** Where {@code charter} stands, for the console's screen. Never throws. */
    static HangarView.Job view(MinecraftServer server, Charter charter) {
        Optional<TowJobData> data = TowJobData.readable(server);
        Optional<TowJobSite> site = TowJobSite.of(server);
        if (data.isEmpty() || site.isEmpty()) {
            return HangarView.Job.NONE;
        }
        Optional<TowJobData.Job> job = data.get().of(charter.id());
        int depth = Depth.of(site.get().level(), site.get().floor().getY());
        if (job.map(TowJobData.Job::done).orElse(false)) {
            return HangarView.Job.NONE;
        }
        if (job.flatMap(TowJobData.Job::wreck).isEmpty()) {
            return new HangarView.Job(HangarView.JobState.OFFERED, depth, false);
        }
        return new HangarView.Job(HangarView.JobState.TAKEN, depth, !job.get().tugUsed());
    }

    /** True while {@code charter} holds the job and has not had its free tug. */
    static boolean owesTug(MinecraftServer server, CharterId charter) {
        return TowJobData.readable(server)
                .flatMap(data -> data.of(charter))
                .map(job -> job.wreck().isPresent() && !job.tugUsed())
                .orElse(false);
    }

    static void useFreeTug(MinecraftServer server, CharterId charter) {
        TowJobData.readable(server)
                .ifPresent(data -> data.of(charter)
                        .ifPresent(job -> data.put(new TowJobData.Job(charter, job.wreck(), job.done(), true))));
    }

    /** Takes the job for the presser's charter: lays its wreck in the chamber. */
    static Optional<Component> take(TerminalAction.Context context) {
        MinecraftServer server = context.server();
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        Optional<TowJobData> data = TowJobData.readable(server);
        if (data.isEmpty()) {
            return refuse("unreadable");
        }
        Optional<TowJobData.Job> job = data.get().of(charter.id());
        if (job.map(TowJobData.Job::done).orElse(false)) {
            return refuse("job_done");
        }
        if (job.flatMap(TowJobData.Job::wreck).isPresent()) {
            return refuse("job_taken");
        }
        Optional<TowJobSite> site = TowJobSite.of(server);
        if (site.isEmpty()) {
            return refuse("job_no_site");
        }
        if (!Serials.get(server).isReadable()) {
            return refuse("serials_unreadable");
        }
        site.get().prepare();
        Optional<Vec3> spot = site.get().freeSpot();
        if (spot.isEmpty()) {
            return refuse("job_crowded");
        }
        ServerLevel level = site.get().level();
        PodEntity wreck = PodRegistry.POD.create(level, EntitySpawnReason.TRIGGERED);
        if (wreck == null) {
            return refuse("pod_failed");
        }
        wreck.setPos(spot.get());
        wreck.setHull(0f);
        PodComponents.register(wreck, charter.id());
        // Recorded before it is added, so that its load already finds the job.
        data.get()
                .put(new TowJobData.Job(
                        charter.id(),
                        Optional.of(wreck.getUUID()),
                        false,
                        job.map(TowJobData.Job::tugUsed).orElse(false)));
        if (!level.addFreshEntity(wreck)) {
            data.get().put(new TowJobData.Job(charter.id(), Optional.empty(), false, false));
            return refuse("pod_failed");
        }
        String serial = PodComponents.registration(wreck).orElseThrow().serial();
        int depth = Depth.of(level, site.get().floor().getY());
        tellCharter(server, charter, Component.translatable("deepcharter.hangar.job.taken", serial, depth));
        return Optional.empty();
    }

    private static Optional<Component> refuse(String reason) {
        return Optional.of(Component.translatable("deepcharter.hangar.refusal." + reason));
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
        if (isHome(server, pod)) {
            deliver(server, charter.get(), job.get(), pod);
        } else {
            teach(level, charter.get(), job.get(), pod);
        }
    }

    /**
     * True when the wreck is in the hangar's bay: off its cable within reach of where a docking tug lets one go, or on
     * the cable of a working pod that has landed in the bay. A tug's wreck waits for the tug to dock.
     */
    private static boolean isHome(MinecraftServer server, PodEntity wreck) {
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (anchor.isEmpty() || wreck.level() != server.overworld()) {
            return false;
        }
        Vec3 bay = Vec3.atBottomCenterOf(anchor.get());
        Optional<PodEntity> tower = PodTowing.tower(wreck);
        if (PodTowing.isTowed(wreck)) {
            return tower.filter(pod -> !pod.chassis().isTug()
                            && pod.onGround()
                            && flatDistance(pod.position(), bay) <= HangarTuning.DEFAULT.bayRadius() + 1.5
                            && Math.abs(pod.getY() - bay.y) <= HOME_HEIGHT)
                    .isPresent();
        }
        return flatDistance(wreck.position(), bay) <= Hangar.farthestDockedWreck()
                && Math.abs(wreck.getY() - bay.y) <= HOME_HEIGHT;
    }

    private static double flatDistance(Vec3 a, Vec3 b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    private static void deliver(MinecraftServer server, Charter charter, TowJobData.Job job, PodEntity wreck) {
        Optional<TowJobData> data = TowJobData.readable(server);
        if (data.isEmpty()) {
            return;
        }
        long bounty = HangarTuning.DEFAULT.jobBounty();
        Optional<CharterRefusal> refused = Charters.sell(server, charter.id(), bounty);
        if (refused.isPresent()) {
            DeepCharter.LOGGER.error(
                    "The tow job's bounty for charter {} was refused: {}", charter.id(), refused.get());
            return;
        }
        // Done before the wreck goes, so its going does not open the job again.
        data.get().put(new TowJobData.Job(charter.id(), Optional.empty(), true, job.tugUsed()));
        Optional<ServerPlayer> hauler = nearestMember(server, charter, wreck);
        if (PodTowing.isTowed(wreck)) {
            PodTowing.detach(wreck);
        }
        // Anything a player stowed in her on the way is theirs, not the Company's.
        if (wreck.cargo().isReadable()) {
            for (ItemStack stowed : wreck.cargo().takeAll(wreck)) {
                wreck.spawnAtLocation((ServerLevel) wreck.level(), stowed);
            }
        }
        wreck.discard();
        tellCharter(server, charter, Component.translatable("deepcharter.hangar.job.paid", Money.format(bounty)));
        if (!Buildings.isAwake(server, Building.PAY_OFFICE)) {
            hauler.ifPresent(player -> giveFuse(player, charter));
        }
    }

    private static void giveFuse(ServerPlayer player, Charter charter) {
        ItemStack fuse = new ItemStack(Building.PAY_OFFICE.fuse());
        if (!player.getInventory().add(fuse)) {
            player.spawnAtLocation(player.level(), fuse);
        }
        tellCharter(
                player.level().getServer(),
                charter,
                Component.translatable(
                        "deepcharter.hangar.job.fuse", player.getGameProfile().name()));
    }

    private static Optional<ServerPlayer> nearestMember(MinecraftServer server, Charter charter, PodEntity wreck) {
        return charter.roster().stream()
                .map(server.getPlayerList()::getPlayer)
                .filter(Objects::nonNull)
                .filter(player -> player.isAlive() && player.level() == wreck.level())
                .min(Comparator.comparingDouble(player -> player.distanceToSqr(wreck)));
    }

    /** The line for where the tow has got to, to each member near who has not had it: tug, hook, then climb. */
    private static void teach(ServerLevel level, Charter charter, TowJobData.Job job, PodEntity wreck) {
        boolean towed = PodTowing.isTowed(wreck);
        // entity-query: only picks which hint a member by the wreck reads. A miss says to bring a tug, which
        // costs nobody anything
        boolean tugAtHand = PodTowing.tower(wreck).isPresent()
                || !level.getEntitiesOfClass(
                                PodEntity.class,
                                wreck.getBoundingBox().inflate(HOOK_EARSHOT),
                                pod -> pod.chassis().isTug())
                        .isEmpty();
        double reach = towed ? HOOK_EARSHOT : NEAR;
        for (UUID member : charter.roster()) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(member);
            if (player == null || player.level() != level || player.distanceToSqr(wreck) > reach * reach) {
                continue;
            }
            Lesson lesson = towed ? Lesson.CLIMB : tugAtHand ? Lesson.HOOK : Lesson.TUG;
            if (!TOLD.add(new Told(member, lesson))) {
                continue;
            }
            player.sendSystemMessage(
                    switch (lesson) {
                        case TUG ->
                            Component.translatable(
                                    job.tugUsed() ? "deepcharter.hangar.job.tug" : "deepcharter.hangar.job.tug_free",
                                    Component.keybind("key.jump"));
                        case HOOK -> Component.translatable("deepcharter.hangar.job.hook");
                        case CLIMB ->
                            Component.translatable("deepcharter.hangar.job.climb", Component.keybind("key.jump"));
                    });
        }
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
        TowJobData.readable(server)
                .ifPresent(data -> data.holding(wreck)
                        .ifPresent(job -> data.put(
                                new TowJobData.Job(job.charter(), Optional.empty(), job.done(), job.tugUsed()))));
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
            person.sendSystemMessage(Component.translatable("deepcharter.hangar.job.sealed"));
        }
        return InteractionResult.SUCCESS;
    }

    private static void tellCharter(MinecraftServer server, Charter charter, Component line) {
        for (UUID member : charter.roster()) {
            ServerPlayer player = server.getPlayerList().getPlayer(member);
            if (player != null) {
                player.sendSystemMessage(line);
            }
        }
    }
}
