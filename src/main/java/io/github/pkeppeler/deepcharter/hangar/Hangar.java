package io.github.pkeppeler.deepcharter.hangar;

import com.google.common.collect.MapMaker;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterEvents;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyEvents;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodHolder;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.terminal.TerminalBlock;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The colony hangar. When the colony is built it gets a console (the {@link HangarTerminal}) and the derelict founding
 * Mole, a wreck that nobody owns. The first Mole the Company issues ({@link MoleIssue}) is that one, repaired, so it is
 * {@code MOLE-0001}.
 *
 * <p>Every method here is safe on a callback path: unreadable hangar data is logged once and skipped.
 */
public final class Hangar {
    /**
     * T06, "The Mole is flying again!": the first Mole a charter gets.
     */
    public static final Identifier MOLE_TRANSMISSION = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t06");
    /** The console stands this far from the hangar anchor, at its east side facing the bay. */
    private static final BlockPos CONSOLE_OFFSET = new BlockPos(5, 0, -3);
    /**
     * Blocks past the bay's places that still count as the bay, for a tug coming home: the places are that far from the
     * anchor at most.
     */
    private static final double BAY_EDGE = 1.5;
    /** Blocks east of the anchor, past the bay's door on the street, where a tow with no place in the bay stands. */
    private static final int BEFORE_BAY = 13;
    /**
     * The roof's blocks over the anchor, and the hatch's cells each way from it, as tools/colony/town.py builds them
     * (#2279).
     */
    private static final int ROOF_UP = 8;

    private static final int HATCH_HALF = 2;
    /**
     * Blocks from the anchor's middle to the ring of places round a hatch: the widest chassis stands clear of the hatch
     * there, and inside the walls.
     */
    private static final double RING = 4.5;
    /** The bay door's span along Z from the anchor's middle. */
    private static final double DOOR_FROM = -2.5;

    private static final double DOOR_TO = 1.5;
    /** Blocks above or below the bay's floor a tug may stand and count as in the bay. */
    private static final double BAY_HEIGHT = 2.0;

    private static final int TICKS_PER_SECOND = 20;

    /**
     * A launched tug in the bay with a player told: the game tick its wait started, the last time a player aboard was
     * told, and the players told. {@code told} is the map's own set, changed in place on the server thread.
     */
    private record CameIn(long since, Set<UUID> told) {}

    /**
     * Each launched tug in the bay whose wait has started, server thread only. Weak by identity, so a tug that goes
     * another way holds nothing; not saved, so after a restart a tug in the bay waits for a player to board and tells
     * them again.
     */
    private static final Map<PodEntity, CameIn> CAME_IN =
            new MapMaker().weakKeys().makeMap();

    /**
     * For each tug in the bay with a stuck tow, the players aboard who have been told and the game tick each was last
     * told at. A player is forgotten when they get off, and the tug when it leaves the bay or its tow is seen to be no
     * longer stuck: an empty tug returns before the tow is looked at, so its entry stays, with no players in it, until
     * someone boards. Server thread only, weak and not saved, as {@link #CAME_IN}.
     */
    private static final Map<PodEntity, Map<UUID, Long>> TOLD_STUCK =
            new MapMaker().weakKeys().makeMap();

    private static final Identifier AFTER_UNLOADS =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hangar_after_unloads");

    private Hangar() {}

    static void register() {
        ColonyEvents.BUILT.register(Hangar::onBuilt);
        ServerEntityEvents.ENTITY_LOAD.register(Hangar::onLoad);
        PodEvents.REGISTERED.register(Hangar::onRegistered);
        CharterEvents.FOUNDED.register(
                (server, charter) -> charter.director().ifPresent(director -> followOwner(server, director)));
        CharterEvents.JOINED.register((server, charter, player) -> followOwner(server, player));
        CharterEvents.REVIVED.register((server, charter, director) -> followOwner(server, director));
        PodEvents.HELD_BY.register((pod, player) -> pod.level() instanceof ServerLevel level
                && HangarData.readable(level.getServer())
                        .flatMap(data -> data.slotOf(player))
                        .map(slot -> slot.pod().equals(pod.getUUID()))
                        .orElse(false));
        CharterEvents.REMOVAL_TOLD.register((server, player, charter) -> HangarData.readable(server)
                .flatMap(data -> data.slotOf(player.getUUID()))
                // A wreck cannot be driven, so it gets its own line.
                .ifPresent(slot -> player.sendSystemMessage(
                        slot.wrecked()
                                ? Component.translatable("deepcharter.hangar.mole_follows_wrecked")
                                : Component.translatable("deepcharter.hangar.mole_follows", charter.name()))));
        PodEvents.WRITTEN_OFF.register(pod -> pod.level() instanceof ServerLevel level
                && HangarData.readable(level.getServer())
                        .map(data -> data.isCondemned(pod.getUUID()))
                        .orElse(false));
        PodEvents.ON_RECORD.register((server, pod) -> HangarData.readable(server)
                .map(data -> data.isOnRecord(pod))
                // Nothing is known to be gone while the records cannot be read.
                .orElse(true));
        PodEvents.AFTER_TICK.register(Hangar::watchTug);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            tellOwedMove(handler.getPlayer());
            tellOwedTow(handler.getPlayer());
            tellOwedPacks(handler.getPlayer());
        });
        WreckEvents.WRECKED.register(pod -> markWrecked(pod, true));
        WreckEvents.RESTORED.register(Hangar::onRestored);
        WreckEvents.AT_HOME.register(Hangar::isAtHome);
        // Last: a removal listener that throws then leaves the place held.
        ServerEntityEvents.ENTITY_UNLOAD.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER_UNLOADS);
        ServerEntityEvents.ENTITY_UNLOAD.register(AFTER_UNLOADS, Hangar::onUnload);
        MoleIssue.register();
        SpareFuel.register();
        WriteOff.register();
        Scrap.register();
        RoadArrival.register();
    }

    /** A wreck was made a working pod again: its place says so. */
    private static void onRestored(PodEntity pod) {
        WriteOff.disarm(pod.getUUID());
        markWrecked(pod, false);
        if (pod.level() instanceof ServerLevel level) {
            LostPods.readable(level.getServer()).ifPresent(lost -> lost.forget(pod.getUUID()));
        }
    }

    /**
     * A pod that is removed for good (killed or discarded, not unloaded with its chunk or moved across a seam) frees
     * the place it held, so no way of losing a Mole can lock its owner out of another.
     */
    private static void onUnload(Entity entity, ServerLevel level) {
        if (!(entity instanceof PodEntity pod)) {
            return;
        }
        Entity.RemovalReason reason = pod.getRemovalReason();
        if (reason != Entity.RemovalReason.KILLED && reason != Entity.RemovalReason.DISCARDED) {
            WriteOff.note(pod);
            return;
        }
        HangarData.readable(level.getServer()).ifPresent(data -> {
            WriteOff.removed(level, pod, data.slotHolding(pod.getUUID()));
            data.release(pod.getUUID());
            data.releaseTug(pod.getUUID());
        });
    }

    /** Records on the pod's Mole place, if it holds one, whether the pod is a wreck. Never throws. */
    private static void markWrecked(PodEntity pod, boolean wrecked) {
        if (pod.level() instanceof ServerLevel level) {
            HangarData.readable(level.getServer()).ifPresent(data -> data.markWrecked(pod.getUUID(), wrecked));
        }
    }

    /** Puts on each loaded Mole whose it is, for its label ({@link PodHolder}). Never throws. */
    static void labelMoles(MinecraftServer server) {
        HangarData.readable(server)
                .ifPresent(data -> data.state()
                        .moles()
                        .forEach(slot -> podOf(server, slot.pod()).ifPresent(pod -> {
                            PodHolder holder = new PodHolder(slot.player(), nameOf(server, slot.player()));
                            if (!holder.equals(pod.getAttached(PodHolder.TYPE))) {
                                pod.setAttached(PodHolder.TYPE, holder);
                            }
                        })));
    }

    static String nameOf(MinecraftServer server, UUID player) {
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online != null) {
            return online.getGameProfile().name();
        }
        return server.services()
                .nameToIdCache()
                .get(player)
                .map(NameAndId::name)
                .orElse("?");
    }

    /** Whether {@code player} holds a Mole, wreck or not; false while the records cannot be read. */
    public static boolean holdsMole(MinecraftServer server, UUID player) {
        return HangarData.readable(server)
                .map(data -> data.slotOf(player).isPresent())
                .orElse(false);
    }

    /**
     * A player's Mole goes with them (#2196): on the charter they are on now, their pod is recorded as that charter's
     * and registered to it, wreck or not, under its own serial. Fitted parts keep their stamp, so they count only for
     * the charter that bought them. A pod that is not loaded is registered when it loads ({@link #onLoad}). Never
     * throws.
     */
    private static void followOwner(MinecraftServer server, UUID player) {
        Optional<HangarData> data = HangarData.readable(server);
        Optional<Charter> charter = Charters.readableCharterOf(server, player);
        if (data.isEmpty() || charter.isEmpty()) {
            return;
        }
        // Their rescue tugs out are theirs too: they must still be able to board them (#2217).
        data.get()
                .tugsOf(player)
                .forEach(tug -> reassignPod(server, tug.pod(), charter.get().id()));
        data.get().slotOf(player).ifPresent(slot -> {
            WriteOff.disarm(slot.pod());
            moveMole(server, data.get(), slot, charter.get().id());
            reassignPod(server, slot.pod(), charter.get().id());
        });
    }

    /** Puts the pod {@code pod}, loaded or not, on {@code charter}'s books. */
    private static void reassignPod(MinecraftServer server, UUID pod, CharterId charter) {
        WreckSightings.reassign(server, pod, charter);
        podOf(server, pod).ifPresent(loaded -> PodComponents.transfer(loaded, charter));
    }

    /**
     * Records the Mole of {@code slot} as {@code charter}'s. When another charter held it, its owner is told, as the
     * parts that charter bought stop working: from the hangar's record, so also for a pod that is not loaded. An owner
     * who is offline is told at their next login.
     */
    private static void moveMole(MinecraftServer server, HangarData data, HangarData.Slot slot, CharterId charter) {
        boolean changed = data.state().held().stream()
                .anyMatch(held -> !held.charter().equals(charter) && held.pods().contains(slot.pod()));
        data.moveHeld(charter, slot.pod());
        if (!changed) {
            return;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(slot.player());
        if (owner == null) {
            data.oweMoveNotice(slot.player());
        } else {
            tellMoved(owner, slot);
        }
    }

    private static void tellMoved(ServerPlayer owner, HangarData.Slot slot) {
        owner.sendSystemMessage(slot.serial()
                .map(serial -> Component.translatable("deepcharter.hangar.mole_came", serial))
                .orElseGet(() -> Component.translatable("deepcharter.hangar.mole_came_unnamed")));
    }

    /** Tells a joining player of a move of their Mole that happened while they were away. Never throws. */
    private static void tellOwedMove(ServerPlayer player) {
        HangarData.readable(player.level().getServer()).ifPresent(data -> {
            if (data.takeMoveNotice(player.getUUID())) {
                data.slotOf(player.getUUID()).ifPresent(slot -> tellMoved(player, slot));
            }
        });
    }

    /**
     * Tells the owner of a working pod a docking tug brought home where it is (#2276): the holder of its Mole place,
     * now or at their next login, else the charter's members who are online. The tug's crew know from the dock's own
     * line, unless the pod is not in the bay or needs fuel.
     */
    private static void tellTowedHome(MinecraftServer server, PodEntity pod, List<Entity> crew, Landing landing) {
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty()) {
            return;
        }
        Optional<UUID> holder = data.get().slotHolding(pod.getUUID()).map(HangarData.Slot::player);
        List<ServerPlayer> owners = holder.isPresent()
                ? Optional.ofNullable(server.getPlayerList().getPlayer(holder.get())).stream()
                        .toList()
                : PodComponents.registration(pod)
                        .flatMap(registration -> Charters.readableFind(server, registration.owner()))
                        .stream()
                        .flatMap(charter -> charter.roster().stream())
                        .map(server.getPlayerList()::getPlayer)
                        .filter(Objects::nonNull)
                        .toList();
        if (holder.isPresent() && owners.isEmpty()) {
            data.get().oweTowNotice(holder.get());
        }
        boolean dry = needsFuel(pod);
        Component name = PodTowing.nameOf(pod);
        MutableComponent line = switch (landing) {
            case IN_BAY -> Component.translatable("deepcharter.hangar.towed_home", name);
            case BEFORE_BAY -> Component.translatable("deepcharter.hangar.towed_before_bay", name);
            case LEFT ->
                Component.translatable(
                        "deepcharter.hangar.towed_left", name, pod.getBlockX(), pod.getBlockY(), pod.getBlockZ());
        };
        if (dry) {
            line.append(Component.translatable("deepcharter.hangar.towed_home.fill"));
        }
        owners.stream()
                .filter(owner -> landing != Landing.IN_BAY || dry || !crew.contains(owner))
                .forEach(owner -> owner.sendSystemMessage(line));
    }

    private static boolean needsFuel(PodEntity pod) {
        return pod.stranded() || PodFuel.isLow(pod.fuel());
    }

    /** Tells a joining player of the packs that went home from wrecks they paid for. Never throws. */
    private static void tellOwedPacks(ServerPlayer player) {
        HangarData.readable(player.level().getServer())
                .ifPresent(data -> data.takePackNotices(player.getUUID())
                        .forEach(notice ->
                                player.sendSystemMessage(HangarTerminal.wentHome(notice.pilot(), notice.serial()))));
    }

    /** Tells a joining player of their Mole that was towed home while they were away. Never throws. */
    private static void tellOwedTow(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        HangarData.readable(server).ifPresent(data -> {
            if (!data.takeTowNotice(player.getUUID())) {
                return;
            }
            data.slotOf(player.getUUID()).ifPresent(slot -> {
                MutableComponent line = slot.serial()
                        .map(serial -> Component.translatable("deepcharter.hangar.towed_home", serial))
                        .orElseGet(() -> Component.translatable("deepcharter.hangar.towed_home_unnamed"));
                if (podOf(server, slot.pod()).filter(Hangar::needsFuel).isPresent()) {
                    line.append(Component.translatable("deepcharter.hangar.towed_home.fill"));
                }
                player.sendSystemMessage(line);
            });
        });
    }

    /**
     * Whether {@code player} has tugs out and every one is loaded and dry, so none of them flies anywhere. A tug out of
     * the loaded world is not known to be dry: with one such, false.
     */
    public static boolean allTugsDry(MinecraftServer server, ServerPlayer player) {
        List<HangarData.Tug> own = HangarData.readable(server)
                .map(data -> data.tugsOf(player.getUUID()))
                .orElse(List.of());
        return !own.isEmpty()
                && own.stream()
                        .allMatch(tug -> podOf(server, tug.pod())
                                .filter(PodEntity::stranded)
                                .isPresent());
    }

    /**
     * The tug to send {@code player} to (#2271): the loaded one with something on its cable, else the nearest loaded
     * one that can fly; empty with neither.
     */
    public static Optional<PodEntity> usefulTug(MinecraftServer server, ServerPlayer player) {
        List<PodEntity> loaded = loadedTugs(server, player);
        return loaded.stream()
                .filter(PodTowing::isTowing)
                .findFirst()
                .or(() -> nearest(player, loaded.stream().filter(tug -> !tug.stranded())));
    }

    /** The nearest loaded tug of {@code player}, dry or not: the one to fill when every one is dry. */
    public static Optional<PodEntity> nearestTug(MinecraftServer server, ServerPlayer player) {
        return nearest(player, loadedTugs(server, player).stream());
    }

    /** The loaded tugs of {@code player}. */
    public static List<PodEntity> loadedTugs(MinecraftServer server, ServerPlayer player) {
        return HangarData.readable(server).stream()
                .flatMap(data -> data.tugsOf(player.getUUID()).stream())
                .flatMap(tug -> podOf(server, tug.pod()).stream())
                .toList();
    }

    /** The nearest of {@code tugs} to {@code player}, one in their level before any elsewhere. */
    private static Optional<PodEntity> nearest(ServerPlayer player, Stream<PodEntity> tugs) {
        return tugs.min(Comparator.comparingDouble((PodEntity tug) -> tug.level() == player.level() ? 0 : 1)
                .thenComparingDouble(tug -> tug.distanceToSqr(player)));
    }

    /**
     * Destroys a written-off wreck with its parts and cargo, without a drop, and frees nothing: the caller frees the
     * place. The packs it holds are handed back first. One that is not loaded is condemned, its chunk asked for ({@link
     * WriteOff#look}), and finished when it loads ({@link #finishCondemned}). It is off its cable and the map at once
     * either way. A pod that left no wreck is condemned too: a crash may bring it back.
     *
     * @param writer the owner of a Mole, handed a pack whose pilot is away; empty for a crew's pod, which waits for
     * them
     * @param payer who gave it up, told when a pilot's pack goes home from it
     */
    static void destroyWreck(MinecraftServer server, HangarData data, UUID id, Optional<UUID> writer, UUID payer) {
        Optional<PodEntity> pod = podOf(server, id);
        Optional<GlobalPos> at = wreckPosition(server, id);
        data.condemn(id, writer, Optional.of(payer));
        LostPods.readable(server).ifPresent(lost -> at.ifPresent(place -> lost.waitAt(id, place)));
        PodTowing.letGo(server, id);
        pod.ifPresent(loaded -> finishCondemned(server, data, loaded));
        WreckSightings.forget(server, id);
        if (pod.isEmpty()) {
            at.ifPresent(place -> WriteOff.look(server, place));
        }
    }

    /**
     * Ends a loaded condemned wreck: hands back the packs it can, and destroys it unless a pack's owner is away or it
     * holds data this build cannot read. Returns whether it is kept for a pack's owner. Never throws.
     */
    private static boolean finishCondemned(MinecraftServer server, HangarData data, PodEntity pod) {
        // Before it may be kept: a wreck given up is on no cable.
        PodTowing.letGo(server, pod.getUUID());
        if (Wrecks.holdsUnreadable(pod)) {
            DeepCharter.LOGGER.warn(
                    "The condemned wreck {} is kept: its hold, strongbox or pack is of a version this build cannot read",
                    pod.getUUID());
            return false;
        }
        Optional<UUID> writer = data.writerOf(pod.getUUID());
        HangarTerminal.handBackPack(server, pod, writer, data.payerOf(pod.getUUID()));
        if (Wrecks.packHasNoRecipient(server, pod, writer)) {
            return true;
        }
        keepStrongbox(pod);
        // A write-off destroys what the wreck holds, the player's own choice on the second press, so nothing is taken.
        Pods.remove(pod, PodReason.GIVEN_UP);
        data.forgetCondemned(pod.getUUID());
        LostPods.readable(server).ifPresent(lost -> lost.finished(pod.getUUID()));
        return false;
    }

    /**
     * Tries again to finish the condemned wrecks that are loaded and waiting for a pack's owner, and says of each that
     * still waits that it does. Only this pass says it, so it follows the write-off's own line. Never throws.
     */
    static void finishCondemned(MinecraftServer server) {
        HangarData.readable(server)
                .ifPresent(data -> List.copyOf(data.state().condemned())
                        .forEach(id -> podOf(server, id).ifPresent(pod -> {
                            if (finishCondemned(server, data, pod)) {
                                WriteOff.packWaits(server, pod);
                            }
                        })));
    }

    /**
     * Before a written-off wreck is destroyed: its strongbox's contents go home to its owner charter (#1878), as a
     * wreck's would have. Where they cannot (no owner, unreadable records) they go with the wreck, and the log names
     * them, so nothing a charter put in a strongbox is lost without a trace.
     */
    private static void keepStrongbox(PodEntity pod) {
        if (!PodStrongbox.sendHome(pod)) {
            PodStrongbox.readable(pod)
                    .filter(PodStrongbox::holdsAnything)
                    .ifPresent(box -> DeepCharter.LOGGER.warn(
                            "Pod {}: its strongbox could not go home and goes with the written-off wreck: {}",
                            pod.getUUID(),
                            box.held()));
        }
    }

    /**
     * Whether a wreck at {@code wreck} is home: within reach of the console at {@code console}, which restores or
     * scraps it.
     */
    public static boolean isHome(BlockPos console, Vec3 wreck) {
        return wreck.distanceTo(Vec3.atCenterOf(console)) <= HangarTuning.DEFAULT.wreckRadius();
    }

    /** Whether a wreck in the block {@code pos} of {@code level} is home by the colony's console ({@link #isHome}). */
    public static boolean isByTheColonyConsole(MinecraftServer server, ResourceKey<Level> level, BlockPos pos) {
        return level == Level.OVERWORLD
                && consolePos(server)
                        .filter(console -> isHome(console, Vec3.atBottomCenterOf(pos)))
                        .isPresent();
    }

    /**
     * Where the wreck {@code pod} is: the pod's block while it is loaded, else where it was last seen. The wreck marker
     * and the objective line both ask this, so they never point at two places.
     */
    public static Optional<GlobalPos> wreckPosition(MinecraftServer server, UUID pod) {
        return podOf(server, pod)
                .map(found -> GlobalPos.of(found.level().dimension(), found.blockPosition()))
                .or(() -> WreckSightings.lastSeen(server, pod));
    }

    /** Where the colony's console stands; empty before the colony is built. */
    public static Optional<BlockPos> consolePos(MinecraftServer server) {
        return Colony.anchor(server, ColonyAnchor.HANGAR).map(anchor -> anchor.offset(CONSOLE_OFFSET));
    }

    /**
     * Places the console on every build, since a rebuild clears the pad (its power lives in {@code TownPower}), and the
     * derelict Mole once. A colony built before the hangar existed is not given one.
     */
    public static void onBuilt(MinecraftServer server, ColonySite.Placed colony) {
        ServerLevel level = server.overworld();
        BlockPos anchor = ColonyAnchor.HANGAR.in(colony.anchors());
        placeConsole(level, anchor);
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty() || data.get().state().derelict().isPresent()) {
            return;
        }
        Optional<PodEntity> placed =
                Pods.spawn(level, PodRegistry.POD, EntitySpawnReason.STRUCTURE, PodReason.FOUND, made -> {
                    // Beside the hatch, not under it, so a tow comes down on a clear floor (#2279).
                    made.setPos(freeSlot(level, anchor, Chassis.MOLE).orElseGet(() -> Vec3.atBottomCenterOf(anchor)));
                    made.setHull(0f);
                });
        if (placed.isEmpty()) {
            DeepCharter.LOGGER.error(
                    "Could not place the derelict Mole at {}: it was not made, or the world refused it",
                    anchor.toShortString());
            return;
        }
        PodEntity pod = placed.get();
        data.get().placeDerelict(pod.getUUID());
        DeepCharter.LOGGER.info(
                "Placed the derelict Mole {} in the hangar at {}", pod.getUUID(), anchor.toShortString());
    }

    private static void placeConsole(ServerLevel level, BlockPos anchor) {
        BlockPos console = anchor.offset(CONSOLE_OFFSET);
        if (!level.getBlockState(console).is(HangarTerminal.TYPE.block())) {
            BlockState state = HangarTerminal.TYPE
                    .block()
                    .defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
            TerminalBlock.place(level, console, state, 3);
        }
    }

    /** The pod in {@code player}'s slot, when it is loaded and the hangar's records can be read. */
    public static Optional<PodEntity> moleOf(MinecraftServer server, UUID player) {
        return HangarData.readable(server)
                .flatMap(data -> data.slotOf(player))
                .flatMap(slot -> podOf(server, slot.pod()));
    }

    public static Optional<PodEntity> podOf(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            // entity-query: a miss in every level means the pod is not loaded, which every caller handles: it waits for
            // the pod's ENTITY_LOAD, or condemns it until then
            Entity entity = level.getEntity(id);
            if (entity instanceof PodEntity pod) {
                return Optional.of(pod);
            }
        }
        return Optional.empty();
    }

    /** True for the derelict Mole until it is issued: it is not for sale as a wreck. */
    static boolean isUnrepairedDerelict(HangarData data, UUID pod) {
        HangarData.State state = data.state();
        return !state.founded() && state.derelict().equals(Optional.of(pod));
    }

    /**
     * Whether a wreck at {@code pos} stands where the console restores or scraps it ({@link #isHome}), so the locator
     * passes over it (#2573). The derelict in the bay is one (#2565). False while the hangar's records cannot be read,
     * or before the colony is built.
     */
    private static boolean isAtHome(MinecraftServer server, UUID pod, ResourceKey<Level> level, BlockPos pos) {
        return HangarData.readable(server).isPresent() && isByTheColonyConsole(server, level, pos);
    }

    /**
     * After each tick of a rescue tug (#1627, ADR 0129): a tug out of the bay is marked launched, and a launched tug
     * back in the bay docks once it rests on the floor and {@link HangarTuning#dockSettleTicks} have passed since a
     * player aboard was last told it is over the bay (#1941). Each player aboard is told, with a line and a chime, on
     * the tick it comes in or the tick they board it there; a tug in the bay with nobody aboard waits for a player.
     * Docking uses it up: its pilot steps out, what it carries drops in the bay, the pod it tows comes off the cable
     * (a wreck stays in reach of the console, to restore or scrap; a working pod is {@link #setDown}), and the tug is
     * gone at the end of the tick. It does not dock while a tow of its level lags out of the cable's reach (#2578),
     * on ground that is loaded or not (#2590): a tow lags only where it does not fit, so docking never brings it in. A
     * tow in another level cannot be flown back for from here, and is let go. A tug the player has not yet taken out of
     * the bay stays. Never throws.
     */
    private static void watchTug(PodEntity pod) {
        if (!pod.chassis().isTug()
                || pod.isRemoved()
                || !(pod.level() instanceof ServerLevel level)
                || PodTowing.isTowed(pod)) {
            return;
        }
        MinecraftServer server = level.getServer();
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (anchor.isEmpty()) {
            return;
        }
        if (!inBay(level, server, anchor.get(), pod)) {
            PodTug.markLaunched(pod);
            CAME_IN.remove(pod);
            TOLD_STUCK.remove(pod);
            return;
        }
        if (!PodTug.launched(pod)) {
            return;
        }
        Map<UUID, Long> toldStuck = TOLD_STUCK.get(pod);
        if (toldStuck != null) {
            toldStuck
                    .keySet()
                    .retainAll(pod.getPassengers().stream().map(Entity::getUUID).toList());
        }
        // Nobody to tell and no wait running: nothing to look for, so an empty parked tug walks no entities.
        if (pod.getPassengers().isEmpty() && !CAME_IN.containsKey(pod)) {
            return;
        }
        Optional<PodTowing.FarTow> stuck = PodTowing.farTow(pod);
        if (stuck.isPresent()) {
            // The wait starts over once the tow is back in reach or off the cable.
            CAME_IN.remove(pod);
            // Only once it has landed: the line then takes the place of the landing's own, in the same tick.
            if (pod.onGround()) {
                tellStuck(level, pod, stuck.get());
            }
            return;
        }
        TOLD_STUCK.remove(pod);
        long now = level.getGameTime();
        CameIn came = CAME_IN.get(pod);
        Set<UUID> told = came == null ? new HashSet<>() : came.told();
        List<ServerPlayer> untold = pod.getPassengers().stream()
                .filter(ServerPlayer.class::isInstance)
                .map(ServerPlayer.class::cast)
                .filter(player -> !told.contains(player.getUUID()))
                .toList();
        if (!untold.isEmpty()) {
            // Each player aboard hears it before the wait starts for them, so docking never takes one unawares
            // (#1941): the tick a tug comes in, or the tick a player boards one already in the bay.
            for (ServerPlayer player : untold) {
                tellOverBay(player);
                told.add(player.getUUID());
            }
            CAME_IN.put(pod, new CameIn(now, told));
            return;
        }
        // A tug that came in with nobody aboard waits for a player: its clock starts when one boards.
        if (came == null || !pod.onGround() || now - came.since() < HangarTuning.DEFAULT.dockSettleTicks()) {
            return;
        }
        CAME_IN.remove(pod);
        // A wreck on the cable is in the console's reach wherever the tug docks: see farthestDockedWreck.
        List<PodEntity> brought = PodTowing.towed(pod);
        // One in another level, or not loaded yet, is on the cable too, and comes off it.
        boolean towing = PodTowing.isTowing(pod) || !brought.isEmpty();
        List<Entity> crew = List.copyOf(pod.getPassengers());
        // Before it retires: retiring drops the hold in the bay.
        boolean givenBack = !towing && TowJob.returnTug(server, pod, crew);
        pod.ejectPassengers();
        PodTug.Dropped left = PodTug.retire(pod, PodReason.TAKEN_BACK);
        TowJob.tugDocked(server, brought);
        // A wreck stays where it fell, in the console's reach.
        List<PodEntity> working =
                brought.stream().filter(towed -> !Wrecks.isWreck(towed)).toList();
        for (PodEntity towed : working) {
            tellTowedHome(server, towed, crew, setDown(level, anchor.get(), towed, pod));
        }
        for (Entity member : crew) {
            if (member instanceof ServerPlayer player) {
                // action-bar: deepcharter.hangar.tug_docked deepcharter.hangar.tug_docked_empty
                // action-bar: deepcharter.hangar.tug_docked_free deepcharter.hangar.tug_left.*
                // action-bar: deepcharter.hangar.tug_left_free.*
                player.sendOverlayMessage(Component.translatable(dockedKey(towing, givenBack, left)));
            }
        }
    }

    /** The key of a docking's line. One that left something in the bay says what, so that nobody leaves it there. */
    private static String dockedKey(boolean towing, boolean givenBack, PodTug.Dropped left) {
        if (left.tank() || left.stores()) {
            String what = !left.stores() ? "tank" : left.tank() ? "both" : "hold";
            return "deepcharter.hangar." + (givenBack ? "tug_left_free." : "tug_left.") + what;
        }
        if (towing) {
            return "deepcharter.hangar.tug_docked";
        }
        return givenBack ? "deepcharter.hangar.tug_docked_free" : "deepcharter.hangar.tug_docked_empty";
    }

    /** Makes a docking tug's settle wait {@code ticks} older, as if it had waited. */
    // test-seam: a test that works within one tick stands in for the settle wait
    public static void ageDocking(PodEntity tug, long ticks) {
        CAME_IN.computeIfPresent(tug, (pod, came) -> new CameIn(came.since() - ticks, came.told()));
    }

    /**
     * Says to each player aboard how far back the tug's stuck tow is and what to do: with a chime the first time, then
     * the line alone every {@link HangarTuning#tugStuckRepeatTicks}.
     */
    private static void tellStuck(ServerLevel level, PodEntity tug, PodTowing.FarTow tow) {
        Map<UUID, Long> told = TOLD_STUCK.computeIfAbsent(tug, key -> new HashMap<>());
        long now = level.getGameTime();
        for (Entity member : tug.getPassengers()) {
            if (!(member instanceof ServerPlayer player)) {
                continue;
            }
            Long last = told.get(player.getUUID());
            if (last != null && now - last < HangarTuning.DEFAULT.tugStuckRepeatTicks()) {
                continue;
            }
            // action-bar: deepcharter.hangar.tug_tow_stuck
            player.sendOverlayMessage(Component.translatable(
                    "deepcharter.hangar.tug_tow_stuck", tow.shownBlocks(), Component.keybind("key.use")));
            if (last == null) {
                SoundPackets.playTo(player, DeepSound.UI_REFUSED, SoundSource.NEUTRAL);
            }
            told.put(player.getUUID(), now);
        }
    }

    /** The over-bay line and chime, to one player aboard a tug that came into the bay. */
    private static void tellOverBay(ServerPlayer player) {
        player.sendOverlayMessage(Component.translatable(
                "deepcharter.hangar.tug_over_bay", HangarTuning.DEFAULT.dockSettleTicks() / TICKS_PER_SECOND));
        SoundPackets.playTo(player, DeepSound.UI_CONFIRM, SoundSource.NEUTRAL);
    }

    /**
     * The farthest, in blocks, that a wreck on the cable of a docking tug can be from the console: the bay's edge, the
     * console's place beside the anchor and the cable's reach. {@code RescueTugHangarTest} holds it within {@link
     * HangarTuning#wreckRadius}, so a docked tug always leaves its wreck where the console restores it.
     */
    // test-seam: the docking bound RescueTugHangarTest holds within the console's restore radius
    public static double farthestDockedWreck() {
        return HangarTuning.DEFAULT.bayRadius()
                + BAY_EDGE
                + Math.hypot(CONSOLE_OFFSET.getX(), CONSOLE_OFFSET.getZ())
                + PodTowing.reachBlocks()
                + 1;
    }

    /**
     * True when the pod stands in the bay: in the overworld, within the bay's radius of the anchor and near its floor.
     */
    private static boolean inBay(ServerLevel level, MinecraftServer server, BlockPos anchor, PodEntity pod) {
        return level == server.overworld() && overTheBay(anchor, pod.position());
    }

    /** As {@link #inBay}, for a place of the overworld. */
    private static boolean overTheBay(BlockPos anchor, Vec3 at) {
        Vec3 floor = Vec3.atBottomCenterOf(anchor);
        double dx = at.x - floor.x;
        double dz = at.z - floor.z;
        double reach = HangarTuning.DEFAULT.bayRadius() + BAY_EDGE;
        return dx * dx + dz * dz <= reach * reach && Math.abs(at.y - floor.y) <= BAY_HEIGHT;
    }

    /** As the docking's test: false before the colony is built. */
    public static boolean inBay(MinecraftServer server, PodEntity pod) {
        return pod.level() instanceof ServerLevel level
                && Colony.anchor(server, ColonyAnchor.HANGAR)
                        .filter(anchor -> inBay(level, server, anchor, pod))
                        .isPresent();
    }

    /**
     * The pods that are the console's at {@code console}, to paint, to offer on its pod switch and to move parts to or
     * from (#2439): those in a flat box over the places of the bay or one over those before its door, each as high
     * above and below the floor as {@link #inBay} allows. The boxes hold the middle of the bay, which is no place.
     */
    static List<PodEntity> podsAtBay(ServerLevel level, BlockPos console) {
        BlockPos anchor = console.subtract(CONSOLE_OFFSET);
        List<AABB> areas = Stream.of(anchor, anchor.offset(BEFORE_BAY, 0, 0))
                .map(middle -> {
                    AABB held = Chassis.drawn().stream()
                            .flatMap(chassis ->
                                    places(level, middle, chassis).stream().map(place -> boxAt(place, chassis)))
                            .reduce(AABB::minmax)
                            .orElseThrow();
                    return new AABB(
                            held.minX,
                            middle.getY() - BAY_HEIGHT,
                            held.minZ,
                            held.maxX,
                            middle.getY() + BAY_HEIGHT,
                            held.maxZ);
                })
                .toList();
        // entity-query: the areas lie within 24 blocks of the console the player stands within reach of, inside the
        // entity-ticking distance that EntityQueryAuditTest measures; a miss refuses before anything is spent or moved
        return level.getEntitiesOfClass(
                PodEntity.class,
                areas.stream().reduce(AABB::minmax).orElseThrow(),
                pod -> areas.stream().anyMatch(area -> area.contains(pod.position())));
    }

    /**
     * A free place in the bay for a new pod of {@code chassis}, the nearest to the anchor first; empty when the bay is
     * full. The places are a bore width and {@link HangarTuning#slotGap()} apart, and a place is free when a pod's box
     * fits there clear of blocks and of other pods. Under a roof with a hatch (#2279) they stand on a ring round it,
     * those in the doorway last, so a tow comes down on a clear floor. In a bay built before the hatch they fill a grid
     * within {@link HangarTuning#bayRadius()} of the anchor, as before.
     */
    public static Optional<Vec3> freeSlot(ServerLevel level, BlockPos anchor, Chassis chassis) {
        return freeSlot(level, anchor, chassis, slot -> true);
    }

    /**
     * {@code key}, or {@code key + "_held_by_tug"} while a tug stands on a place of the bay for {@code chassis}: a crew
     * told to move a pod would not count a tug (#2630).
     */
    public static String bayFullKey(String key, ServerLevel level, BlockPos anchor, Chassis chassis) {
        boolean tug = places(level, anchor, chassis).stream()
                .filter(slot -> LoadedBlocks.isLoaded(level, BlockPos.containing(slot)))
                // entity-query: the bay is told full only with the player in town, where its chunks tick entities
                .anyMatch(slot -> !level.getEntitiesOfClass(
                                PodEntity.class,
                                boxAt(slot, chassis),
                                pod -> pod.chassis().isTug())
                        .isEmpty());
        return tug ? key + "_held_by_tug" : key;
    }

    /**
     * A free place for a rescue tug: as {@link #freeSlot}, but one that leaves at least
     * {@link HangarTuning#molePlacesKeptFromTugs} places a Mole could stand in, so tugs are not sold into them (#2271).
     * The pods that {@code ignored} accepts count as gone.
     */
    private static Optional<Vec3> freeTugSlot(ServerLevel level, BlockPos anchor, Predicate<PodEntity> ignored) {
        return placesBesideMoles(level, anchor, Chassis.TUG, HangarTuning.DEFAULT.molePlacesKeptFromTugs(), ignored)
                .findFirst();
    }

    /** {@link #freeSlot} among the places {@code wanted} accepts that leave room for one more Mole (#2345). */
    public static Optional<Vec3> freeSlotBesideAMole(
            ServerLevel level, BlockPos anchor, Chassis chassis, Predicate<Vec3> wanted) {
        return placesBesideMoles(level, anchor, chassis, 1, pod -> false)
                .filter(wanted)
                .findFirst();
    }

    /** The {@link #freePlaces} that leave at least {@code kept} places a Mole could stand in. */
    private static Stream<Vec3> placesBesideMoles(
            ServerLevel level, BlockPos anchor, Chassis chassis, int kept, Predicate<PodEntity> ignored) {
        List<AABB> molePlaces = freePlaces(level, anchor, Chassis.MOLE, ignored)
                .map(slot -> boxAt(slot, Chassis.MOLE))
                .toList();
        return freePlaces(level, anchor, chassis, ignored)
                .filter(slot -> molePlaces.stream()
                                .filter(mole -> !mole.intersects(boxAt(slot, chassis)))
                                .count()
                        >= kept);
    }

    /**
     * A place for a new rescue tug.
     *
     * @param at        where it stands
     * @param makesRoom the parked tug that must be taken back first
     */
    record TugPlace(Vec3 at, Optional<PodEntity> makesRoom) {}

    /**
     * A place for a tug sold now: a free one, else the one that taking back the oldest tug that was bought, never
     * left and still has its cable would free (#2271). Empty when there is neither.
     */
    static Optional<TugPlace> tugPlace(MinecraftServer server, HangarData data, BlockPos anchor) {
        ServerLevel level = server.overworld();
        Optional<Vec3> free = freeTugSlot(level, anchor, pod -> false);
        if (free.isPresent()) {
            return Optional.of(new TugPlace(free.get(), Optional.empty()));
        }
        return data.state().tugs().stream()
                .flatMap(bought -> podOf(server, bought.pod()).stream())
                .filter(parked -> inBay(server, parked)
                        && !PodTug.launched(parked)
                        && PodTug.hasCable(parked)
                        && clearable(server, parked))
                .flatMap(parked -> freeTugSlot(level, anchor, parked::equals).stream()
                        .map(at -> new TugPlace(at, Optional.of(parked))))
                .findFirst();
    }

    /** A free place in the bay for a Mole that is due (#2271): see {@link #clearedSlot}. */
    static Optional<Vec3> moleSlot(MinecraftServer server, HangarData data, BlockPos anchor) {
        return clearedSlot(server, data, anchor, Chassis.MOLE, pod -> false, at -> true);
    }

    /**
     * A free place in the bay for a pod of {@code chassis} that the hangar owes, among those {@code wanted} accepts. A
     * tug can be driven onto a place after its sale, so the places are kept here too: with none free, the parked tugs
     * on one are moved to free tug places, and one with nowhere to go is taken back, for its price if its cable is
     * still aboard. The pods that {@code gone} accepts count as gone.
     */
    private static Optional<Vec3> clearedSlot(
            MinecraftServer server,
            HangarData data,
            BlockPos anchor,
            Chassis chassis,
            Predicate<PodEntity> gone,
            Predicate<Vec3> wanted) {
        ServerLevel level = server.overworld();
        Optional<Vec3> free =
                freePlaces(level, anchor, chassis, gone).filter(wanted).findFirst();
        if (free.isPresent()) {
            return free;
        }
        for (Vec3 place : places(level, anchor, chassis)) {
            AABB box = boxAt(place, chassis);
            if (!LoadedBlocks.isLoaded(level, BlockPos.containing(place))
                    || !level.noCollision(box)
                    || !wanted.test(place)) {
                continue;
            }
            // entity-query: the player the pod is for is in town, so the bay's chunks are entity-ticking
            List<PodEntity> onIt = level.getEntitiesOfClass(PodEntity.class, box, gone.negate());
            if (onIt.isEmpty() || !onIt.stream().allMatch(pod -> clearable(server, pod))) {
                continue;
            }
            for (PodEntity tug : onIt) {
                Optional<Vec3> to = places(level, anchor, Chassis.TUG).stream()
                        .filter(slot -> fits(level, slot, Chassis.TUG)
                                && !boxAt(slot, Chassis.TUG).intersects(box))
                        .findFirst();
                if (to.isPresent()) {
                    tug.setPos(to.get());
                    tug.setDeltaMovement(Vec3.ZERO);
                } else {
                    takeBack(server, data, tug);
                }
            }
            return Optional.of(place);
        }
        return Optional.empty();
    }

    /**
     * Whether the hangar may move or take back {@code pod}: a tug with nobody in it, on no cable and with nothing on
     * its own, that is not the free tug of an open job and has not just docked.
     */
    private static boolean clearable(MinecraftServer server, PodEntity pod) {
        return pod.chassis().isTug()
                && !pod.isRemoved()
                // It stays in the world to the end of the tick it docks in, and is used up: nothing pays for it.
                && !PodTug.retiring(pod)
                && pod.getPassengers().isEmpty()
                && !PodTowing.isTowed(pod)
                // Wherever its tow is: taking the tug back would leave the pod cabled to nothing.
                && !PodTowing.isTowing(pod)
                && !TowJob.isJobTug(server, pod.getUUID());
    }

    /**
     * Takes a parked tug back and tells its charter, paying it what the tug cost. Without its tow cable nothing is
     * paid, or each sale would leave a cable to keep for nothing ({@link TowJob#returnTug} has the same rule).
     */
    static void takeBack(MinecraftServer server, HangarData data, PodEntity tug) {
        boolean paid = data.tug(tug.getUUID()).filter(record -> !record.free()).isPresent();
        boolean cable = PodTug.hasCable(tug);
        Optional<PodComponents.Registration> registration = PodComponents.registration(tug);
        Component serial = PodTowing.nameOf(tug);
        PodTug.takeBack(tug);
        registration
                .flatMap(owned -> Charters.readableFind(server, owned.owner()))
                .ifPresent(charter -> {
                    boolean repaid = paid
                            && cable
                            && Charters.refund(server, charter.id(), HangarPrices.TUG.refund())
                                    .isEmpty();
                    Component line = repaid
                            ? Component.translatable(
                                    "deepcharter.hangar.tug_taken_back", serial, Money.format(HangarPrices.tug()))
                            : Component.translatable(
                                    paid && !cable
                                            ? "deepcharter.hangar.tug_cleared_no_cable"
                                            : "deepcharter.hangar.tug_cleared",
                                    serial);
                    charter.roster().stream()
                            .map(server.getPlayerList()::getPlayer)
                            .filter(Objects::nonNull)
                            .forEach(member -> member.sendSystemMessage(line));
                });
    }

    /** Where a working pod that a docking tug brought home ends up. */
    private enum Landing {
        /** On a free place of the bay. */
        IN_BAY,
        /** On the street before the bay, which is full. */
        BEFORE_BAY,
        /** Where its cable came off, which may be outside the bay: there is no clear place for it. */
        LEFT
    }

    /**
     * Sets a working pod that {@code tug} brought home on a free place of the bay for its kind, or, with none, on the
     * ground before the bay: a tow trails far enough behind to be left outside, or inside a parked pod.
     */
    private static Landing setDown(ServerLevel level, BlockPos anchor, PodEntity towed, PodEntity tug) {
        Chassis chassis = towed.chassis();
        Predicate<PodEntity> gone = pod -> pod == towed || pod == tug;
        Optional<Place> place =
                chassis.isTug() ? freeTugSlot(level, anchor, gone).map(at -> new Place(at, true)) : Optional.empty();
        place = place.or(() -> freePlaces(level, anchor, chassis, gone)
                        .filter(at -> !playerIn(level, at, chassis))
                        .findFirst()
                        .map(at -> new Place(at, true)))
                .or(() -> beforeBay(level, anchor, chassis, gone));
        if (place.isEmpty()) {
            return Landing.LEFT;
        }
        towed.setPos(place.get().at());
        towed.setDeltaMovement(Vec3.ZERO);
        towed.resetFallDistance();
        return place.get().inBay() ? Landing.IN_BAY : Landing.BEFORE_BAY;
    }

    /** A free place for a pod, in the bay or on the street before it. */
    record Place(Vec3 at, boolean inBay) {}

    /**
     * Where the bare pod for one given up stands: a place of the bay, parked tugs moved off it if need be, or, with
     * none, one on the ground before the bay. Never where a player stands.
     */
    static Optional<Place> barePlace(
            MinecraftServer server, HangarData data, BlockPos anchor, Chassis chassis, Predicate<PodEntity> gone) {
        ServerLevel level = server.overworld();
        return clearedSlot(server, data, anchor, chassis, gone, at -> !playerIn(level, at, chassis))
                .map(at -> new Place(at, true))
                .or(() -> beforeBay(level, anchor, chassis, gone));
    }

    private static Optional<Place> beforeBay(
            ServerLevel level, BlockPos anchor, Chassis chassis, Predicate<PodEntity> gone) {
        return freePlaces(level, anchor.offset(BEFORE_BAY, 0, 0), chassis, gone)
                .filter(at -> !level.noCollision(boxAt(at, chassis).move(0, -0.1, 0)) && !playerIn(level, at, chassis))
                .findFirst()
                .map(at -> new Place(at, false));
    }

    /** Whether a player stands where a pod of {@code chassis} at {@code at} would: nobody gets one built round them. */
    static boolean playerIn(ServerLevel level, Vec3 at, Chassis chassis) {
        AABB box = boxAt(at, chassis);
        return level.players().stream()
                .anyMatch(player ->
                        !player.isSpectator() && player.getBoundingBox().intersects(box));
    }

    private static AABB boxAt(Vec3 at, Chassis chassis) {
        return PodRegistry.typeOf(chassis).getDimensions().makeBoundingBox(at);
    }

    /** {@link #freeSlot} among the places {@code wanted} accepts: it looks on past one that is turned down. */
    public static Optional<Vec3> freeSlot(ServerLevel level, BlockPos anchor, Chassis chassis, Predicate<Vec3> wanted) {
        return freePlaces(level, anchor, chassis, pod -> false).filter(wanted).findFirst();
    }

    /**
     * The loaded places of the bay where a pod of {@code chassis} fits, the pods that {@code ignored} accepts counted
     * as gone, in the order they are filled.
     */
    private static Stream<Vec3> freePlaces(
            ServerLevel level, BlockPos anchor, Chassis chassis, Predicate<PodEntity> ignored) {
        return places(level, anchor, chassis).stream()
                .filter(slot ->
                        LoadedBlocks.isLoaded(level, BlockPos.containing(slot)) && fits(level, slot, chassis, ignored));
    }

    /** Every place of the bay for {@code chassis}, taken or not, in the order they are filled. */
    // test-seam: HangarPodReachTest walks every place, those something already stands on too
    public static List<Vec3> places(ServerLevel level, BlockPos anchor, Chassis chassis) {
        HangarTuning tuning = HangarTuning.DEFAULT;
        int spacing = chassis.boreWidth() + tuning.slotGap();
        Vec3 middle = Vec3.atBottomCenterOf(anchor);
        Comparator<Vec3> nearest = Comparator.comparingDouble(slot -> slot.distanceToSqr(middle));
        List<Vec3> slots = new ArrayList<>();
        // The grid only where the roof is seen to be solid. With the frame's chunk not loaded it is the ring, which is
        // clear of a hatch, and is floor in a bay without one.
        if (hatch(level, anchor).equals(Optional.of(false))) {
            int reach = tuning.bayRadius() / spacing * spacing;
            for (int dx = -reach; dx <= reach; dx += spacing) {
                for (int dz = -reach; dz <= reach; dz += spacing) {
                    slots.add(Vec3.atBottomCenterOf(anchor.offset(dx, 0, dz)));
                }
            }
            slots.sort(nearest);
            return slots;
        }
        // As many steps along each side of the ring as keep two pods a slot gap apart.
        int steps = (int) (2 * RING / spacing);
        for (int i = 0; i <= steps; i++) {
            for (int j = 0; j <= steps; j++) {
                if (i == 0 || i == steps || j == 0 || j == steps) {
                    slots.add(middle.add(-RING + i * 2 * RING / steps, 0, -RING + j * 2 * RING / steps));
                }
            }
        }
        double half = chassis.width() / 2;
        slots.sort(Comparator.<Vec3, Boolean>comparing(slot -> inDoorway(slot.subtract(middle), half))
                .thenComparing(nearest));
        return slots;
    }

    /** Whether a place {@code off} from the anchor's middle is on the way in from the bay's door, on the east side. */
    private static boolean inDoorway(Vec3 off, double half) {
        return off.x > 0 && off.z + half > DOOR_FROM && off.z - half < DOOR_TO;
    }

    /**
     * Whether the roof over the anchor has the hatch's frame of luminous paint (#2279). The frame is Company property
     * and cannot be broken; what a player puts in the hole changes nothing. Empty where the frame is not loaded.
     */
    private static Optional<Boolean> hatch(ServerLevel level, BlockPos anchor) {
        BlockPos frame = anchor.above(ROOF_UP).east(HATCH_HALF + 1);
        return LoadedBlocks.isLoaded(level, frame)
                ? Optional.of(level.getBlockState(frame).is(ColonyKit.LUME_BAND))
                : Optional.empty();
    }

    /**
     * Whether the colony's hangar has a hatch in its roof. False in a colony built before it, and while its roof is not
     * loaded, so a line that asks says nothing untrue.
     */
    public static boolean colonyHasHatch(MinecraftServer server) {
        return Colony.anchor(server, ColonyAnchor.HANGAR)
                .filter(anchor -> hatch(server.overworld(), anchor).orElse(false))
                .isPresent();
    }

    /** Whether a pod of {@code chassis} standing at {@code at} is clear of blocks and of other pods. */
    static boolean fits(ServerLevel level, Vec3 at, Chassis chassis) {
        return fits(level, at, chassis, pod -> false);
    }

    /** {@link #fits} with the pods that {@code ignored} accepts counted as gone. */
    private static boolean fits(ServerLevel level, Vec3 at, Chassis chassis, Predicate<PodEntity> ignored) {
        AABB box = boxAt(at, chassis);
        return level.noCollision(box)
                // entity-query: the caller is a player at a console or walking up to the bays, so the chunks here are
                // entity-ticking and the lookup finds a pod
                && level.getEntitiesOfClass(PodEntity.class, box, ignored.negate())
                        .isEmpty();
    }

    /**
     * Records a pod that is in the world as its owner's the moment it is registered: the price of the next pod counts
     * from saved data, not from the pods that happen to be loaded. A pod registered before it is added is recorded when
     * it loads ({@link #onLoad}), so a pod that is never added (a refused purchase) is never counted.
     */
    private static void onRegistered(PodEntity pod, CharterId owner) {
        // A tug is used up when it docks: it is no pod of the charter's to count (#1627).
        if (pod.chassis().isTug()) {
            return;
        }
        // entity-query: asks only whether the pod in hand is in its level yet: a miss means "not added", and onLoad
        // records it when it is
        if (pod.level() instanceof ServerLevel level && level.getEntity(pod.getUUID()) == pod) {
            HangarData.readable(level.getServer()).ifPresent(data -> data.hold(owner, pod.getUUID()));
        }
    }

    private static void onLoad(Entity entity, ServerLevel level) {
        if (!(entity instanceof PodEntity pod)) {
            return;
        }
        Optional<HangarData> data = HangarData.readable(level.getServer());
        if (data.isEmpty()) {
            return;
        }
        if (pod.chassis().isTug()) {
            // Its buyer may have changed charter while it was away.
            data.get()
                    .tug(pod.getUUID())
                    .flatMap(tug -> Charters.readableCharterOf(level.getServer(), tug.player()))
                    .ifPresent(charter -> PodComponents.transfer(pod, charter.id()));
            return;
        }
        if (data.get().isCondemned(pod.getUUID())) {
            finishCondemned(level.getServer(), data.get(), pod);
            return;
        }
        // Its owner may have changed charter while it was away.
        data.get()
                .slotHolding(pod.getUUID())
                .flatMap(slot -> Charters.readableCharterOf(level.getServer(), slot.player()))
                .ifPresent(charter -> {
                    data.get()
                            .slotHolding(pod.getUUID())
                            .ifPresent(slot -> moveMole(level.getServer(), data.get(), slot, charter.id()));
                    PodComponents.transfer(pod, charter.id());
                });
        // A pod registered before the hangar recorded every registration is recorded when it loads.
        PodComponents.registration(pod).ifPresent(registration -> data.get().hold(registration.owner(), pod.getUUID()));
        WriteOff.loaded(level.getServer(), data.get(), pod);
        if (data.get().state().derelict().equals(Optional.of(pod.getUUID()))) {
            giveLegacyFoundingPlace(level.getServer(), data.get(), pod);
            completeFounding(level.getServer(), data.get());
        }
    }

    /**
     * A founding Mole repaired before the one-Mole rule (data of version 1) has no place on record, because the repair
     * kept only the charter. It is given to the Director of the founding charter, once, unless they have a place
     * already. Other Moles of an older world hold no place: the rule counts only what is crafted after it (ADR 0117).
     * Never throws.
     */
    private static void giveLegacyFoundingPlace(MinecraftServer server, HangarData data, PodEntity pod) {
        HangarData.State state = data.state();
        if (!state.legacyFoundingPlace() || !state.founded() || state.founder().isEmpty()) {
            return;
        }
        Optional<Charter> founder =
                Charters.readableFind(server, state.founder().get());
        if (founder.isEmpty()) {
            // The charters cannot be read, or the founder is gone: try again at the next load.
            return;
        }
        founder.flatMap(Charter::director)
                .filter(director -> data.slotOf(director).isEmpty()
                        && data.slotHolding(pod.getUUID()).isEmpty())
                .ifPresent(director -> data.claim(
                        director,
                        pod.getUUID(),
                        Wrecks.isWreck(pod),
                        PodComponents.registration(pod).map(PodComponents.Registration::serial)));
        data.settleFoundingPlace();
    }

    /**
     * Gives the founding Mole to the charter that repaired it: registers it (which gives it its serial) and restores
     * it. A Mole that is not loaded now is finished when it loads. Never throws.
     */
    private static void completeFounding(MinecraftServer server, HangarData data) {
        HangarData.State state = data.state();
        if (state.founded() || state.founder().isEmpty() || state.derelict().isEmpty()) {
            return;
        }
        Optional<PodEntity> pod = podOf(server, state.derelict().get());
        if (pod.isEmpty()) {
            return;
        }
        CharterId founder = state.founder().get();
        try {
            if (PodComponents.registration(pod.get()).isEmpty()) {
                if (!Serials.get(server).isReadable()) {
                    // Logged once by the check; the hangar tries again when the Mole loads.
                    return;
                }
                PodComponents.register(pod.get(), founder);
            }
            if (Wrecks.isWreck(pod.get())) {
                Wrecks.restore(pod.get(), pod.get().maxHull());
            }
            data.hold(founder, pod.get().getUUID());
            data.markFounded();
            String serial = PodComponents.registration(pod.get()).orElseThrow().serial();
            if (!serial.equals("MOLE-0001")) {
                DeepCharter.LOGGER.warn(
                        "The founding Mole got the serial {}, not MOLE-0001: another Mole was registered before the hangar console was repaired",
                        serial);
            }
        } catch (RuntimeException e) {
            DeepCharter.LOGGER.error(
                    "Could not give the founding Mole to charter {}: it stays as it is, and the hangar tries again when it loads",
                    founder,
                    e);
            return;
        }
        // The Mole is the founder's now: Personnel says so (T06), to a charter that still exists.
        if (Charters.readableFind(server, founder).isPresent()) {
            if (HaulRoad.of(server).isEmpty()) {
                Transmissions.fire(server, founder, MOLE_TRANSMISSION);
            }
        }
    }
}
