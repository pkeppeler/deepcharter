package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodEvents;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalNotices;
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrail;
import io.github.pkeppeler.deepcharter.wreck.ShrineWreck;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * Giving up a lost pod at the hangar console, for debt priced by the depth it was lost at (#2419, ADR 0250): the wreck
 * goes with all on it, wherever it lies, and a bare pod of its kind comes at once. A player gives up their own Mole;
 * any member gives up a pod that is the crew's, which is one registered to the charter that holds no player's place.
 */
public final class WriteOff {
    private static final int TICKS_PER_SECOND = 20;
    /** How often, in ticks, a loaded wreck's depth is looked at. */
    private static final int LOOK_TICKS = 10;

    private static final int LOOK_CHUNKS = 2;
    /** How long, in ticks, the console still says what a press did when its page is sent again. */
    private static final int DONE_TICKS = 200;

    /** The first presses. Forgotten when the server stops. */
    private static final TwoPress ARMED = new TwoPress();

    /** What a player's last write-off or scrap did, and the game time. */
    private record Done(Component line, long at) {}

    private static final Map<UUID, Done> DONE = new HashMap<>();

    /**
     * What the console has called each lost pod it listed: a press on one that is gone by then names it, though no
     * record of it is left. Forgotten when the server stops, as the open pages are.
     */
    private static final Map<UUID, Component> LISTED = new HashMap<>();

    /** The wrecks whose waiting pack somebody has read of. Forgotten when the server stops: then it is said again. */
    private static final Set<UUID> PACK_WAITS_SAID = new HashSet<>();

    private WriteOff() {}

    static void register() {
        WreckEvents.WRECKED.register(WriteOff::note);
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, pod -> {
            if (pod.tickCount % LOOK_TICKS == 0) {
                note(pod);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(WriteOff::started);
        // A pack waits in a given-up wreck for its pilot, who may be back by joining or by respawning. Each event fires
        // once the player is on the list; the connection's JOIN does not, so a loaded wreck would find nobody.
        ServerPlayerEvents.JOIN.register(player -> lookForGivenUp(player.level().getServer()));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) ->
                lookForGivenUp(newPlayer.level().getServer()));
        ARMED.register();
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            DONE.clear();
            LISTED.clear();
            PACK_WAITS_SAID.clear();
        });
        TerminalNotices.register((server, player, charter, pos) -> {
            Done done = DONE.get(player.getUUID());
            return done != null
                            && server.overworld().getGameTime() - done.at() < DONE_TICKS
                            && player.level().getBlockState(pos).is(HangarTerminal.TYPE.block())
                    ? List.of(done.line())
                    : List.of();
        });
    }

    /** Keeps {@code line} on the page of the console {@code player} has open, as good news, for a short while. */
    static void say(MinecraftServer server, ServerPlayer player, MutableComponent line) {
        DONE.put(
                player.getUUID(),
                new Done(TerminalNotices.good(line), server.overworld().getGameTime()));
    }

    /**
     * Tells the crew of the given-up wreck {@code pod}, and the pilots whose stacks it holds, that a pack waits in it:
     * once, to whoever of them is online.
     */
    static void packWaits(MinecraftServer server, PodEntity pod) {
        if (PACK_WAITS_SAID.contains(pod.getUUID())) {
            return;
        }
        Set<UUID> readers = new LinkedHashSet<>(Wrecks.packPilots(pod));
        PodComponents.ownerCharter(pod).ifPresent(charter -> readers.addAll(charter.roster()));
        Component given = name(pod.chassis(), PodComponents.registration(pod).map(PodComponents.Registration::serial));
        Component line = Component.translatable("deepcharter.hangar.pack_waits", given);
        readers.stream()
                .map(server.getPlayerList()::getPlayer)
                .filter(Objects::nonNull)
                .forEach(reader -> {
                    reader.sendSystemMessage(line);
                    PACK_WAITS_SAID.add(pod.getUUID());
                });
    }

    /** Notes what the console calls the lost {@code pods} it is about to list. */
    static void listed(List<LostPods.Lost> pods) {
        pods.forEach(pod -> LISTED.put(pod.pod(), name(pod)));
    }

    private static Component name(LostPods.Lost pod) {
        return name(pod.chassis(), pod.serial());
    }

    private static Component name(Chassis chassis, Optional<String> serial) {
        return serial.<Component>map(Component::literal)
                .orElseGet(() -> Component.translatable("deepcharter.chassis." + chassis.id()));
    }

    /** Records a loaded wreck of a crew at the depth it lies now. Cheap for every other pod. Never throws. */
    static void note(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level) || !Wrecks.isWreck(pod)) {
            return;
        }
        MinecraftServer server = level.getServer();
        // Given up, and waiting for a pilot to be back for their pack.
        if (PodEvents.WRITTEN_OFF.invoker().isWrittenOff(pod)) {
            LostPods.readable(server)
                    .ifPresent(
                            lost -> lost.waitAt(pod.getUUID(), GlobalPos.of(level.dimension(), pod.blockPosition())));
            return;
        }
        Optional<PodComponents.Registration> registration = PodComponents.registration(pod);
        // The first tow's wreck is the Company's.
        if (registration.isEmpty() || TowJob.holds(server, pod.getUUID())) {
            return;
        }
        LostPods.readable(server)
                .ifPresent(lost ->
                        lost.put(lost(pod, registration.get().serial(), depthOf(level, pod.blockPosition()), false)));
    }

    /** A pod came into the world. One that works is no loss, whatever a crash left on record. */
    static void loaded(MinecraftServer server, HangarData data, PodEntity pod) {
        if (Wrecks.isKnownToWork(pod)) {
            works(server, data, pod.getUUID());
        } else {
            note(pod);
        }
    }

    private static void works(MinecraftServer server, HangarData data, UUID pod) {
        LostPods.readable(server).ifPresent(lost -> lost.forget(pod));
        data.markWrecked(pod, false);
    }

    private static LostPods.Lost lost(PodEntity pod, String serial, int depth, boolean gone) {
        return new LostPods.Lost(pod.getUUID(), pod.chassis(), Optional.of(serial), depth, gone);
    }

    private static int depthOf(ServerLevel level, BlockPos at) {
        return Math.max(0, Depth.of(level, at.getY()));
    }

    /**
     * {@code pod} has left the world for good. One that the void or a command took is still a loss to give up, but for
     * a Mole with a {@code place}: its owner buys the next one, at what restoring it would have cost.
     */
    static void removed(ServerLevel level, PodEntity pod, Optional<HangarData.Slot> place) {
        Optional<LostPods> data = LostPods.readable(level.getServer());
        Optional<PodComponents.Registration> registration = PodComponents.registration(pod);
        if (data.isEmpty() || registration.isEmpty() || pod.chassis().isTug()) {
            return;
        }
        LostPods lost = data.get();
        lost.finished(pod.getUUID());
        boolean known = lost.of(pod.getUUID()).isPresent();
        // A wreck that is not on record is the first tow's, or was given up.
        if (Pods.writes(pod) || (Wrecks.isWreck(pod) && !known)) {
            lost.forget(pod.getUUID());
            return;
        }
        lost.put(lost(pod, registration.get().serial(), depthOf(level, pod.blockPosition()), true));
        place.ifPresent(slot -> scrapped(lost, slot));
    }

    /** The lost Mole of {@code slot} is gone with nothing paid: the next one its owner buys is priced by it. */
    static void scrapped(LostPods lost, HangarData.Slot slot) {
        lost.of(slot.pod()).ifPresent(gone -> lost.setLastMole(slot.player(), gone.depth()));
        lost.forget(slot.pod());
    }

    /** Asks for the chunks of the wrecks that have to be seen: those given up, and an older world's. */
    // test-seam: a test cannot start the server again
    public static void started(MinecraftServer server) {
        lookForGivenUp(server);
        lookForUnknown(server);
        rememberBadgers(server);
    }

    /** A charter with a lost Badger has had one: a world from before #2551 has no other record of it. */
    private static void rememberBadgers(MinecraftServer server) {
        Optional<LostPods> lost = LostPods.readable(server);
        Optional<HangarData> data = HangarData.readable(server);
        if (lost.isEmpty() || data.isEmpty()) {
            return;
        }
        for (HangarData.Held held : data.get().state().held()) {
            if (held.pods().stream()
                    .flatMap(pod -> lost.get().of(pod).stream())
                    .anyMatch(pod -> pod.chassis().equals(Chassis.BADGER))) {
                ShrineWreck.serve(server, held.charter());
            }
        }
    }

    /** Asks for the chunk at {@code place}, off the server thread, for long enough that the entities in it load. */
    static void look(MinecraftServer server, GlobalPos place) {
        ServerLevel level = server.getLevel(place.dimension());
        if (level != null) {
            level.getChunkSource()
                    .addTicketWithRadius(HangarRegistry.WRECK_LOOK, ChunkPos.containing(place.pos()), LOOK_CHUNKS);
        }
    }

    /**
     * Gives every wreck given up and not yet destroyed its chance: one holds a pack or a full strongbox that has to go
     * home, and it is off every map. A loaded one is finished now, since it will not load again; the chunk of any other
     * is asked for, and its load finishes it. Either way it waits on for a pack whose pilot is not there.
     */
    private static void lookForGivenUp(MinecraftServer server) {
        Hangar.finishCondemned(server);
        Optional<LostPods> lost = LostPods.readable(server);
        Optional<HangarData> data = HangarData.readable(server);
        if (lost.isEmpty() || data.isEmpty()) {
            return;
        }
        // One condemned by an older build is still where it was last seen.
        data.get()
                .state()
                .condemned()
                .forEach(pod -> lost.get()
                        .waitsAt(pod)
                        .or(() -> WreckSightings.lastSeen(server, pod))
                        .ifPresent(place -> look(server, place)));
    }

    /**
     * A world saved before lost pods were recorded has a crew's wreck on its charter's books and where it was last
     * seen, but not what kind it is. Its load records it, so it is looked for until then.
     */
    private static void lookForUnknown(MinecraftServer server) {
        Optional<LostPods> lost = LostPods.readable(server);
        Optional<HangarData> data = HangarData.readable(server);
        if (lost.isEmpty() || data.isEmpty()) {
            return;
        }
        data.get().state().held().stream()
                .flatMap(held -> held.pods().stream())
                .filter(pod ->
                        lost.get().of(pod).isEmpty() && !data.get().isCondemned(pod) && !TowJob.holds(server, pod))
                .forEach(pod -> WreckSightings.lastSeen(server, pod).ifPresent(place -> look(server, place)));
    }

    /** What {@code player} may give up for {@code charter}: their own Mole first, then the crew's pods by serial. */
    static List<LostPods.Lost> open(
            MinecraftServer server, HangarData data, LostPods lost, CharterId charter, UUID player) {
        List<LostPods.Lost> open = new ArrayList<>();
        data.slotOf(player)
                .filter(HangarData.Slot::wrecked)
                .ifPresent(slot -> open.add(lost.of(slot.pod())
                        .orElseGet(() -> new LostPods.Lost(
                                slot.pod(), Chassis.MOLE, slot.serial(), lastDepth(server, slot.pod()), false))));
        lost.all().stream()
                .filter(pod -> HangarTuning.comesBackOnDebt(pod.chassis())
                        && data.slotHolding(pod.pod()).isEmpty()
                        && data.held(charter).contains(pod.pod())
                        && !data.isCondemned(pod.pod()))
                .sorted(Comparator.comparing(pod -> pod.serial().orElse("")))
                .forEach(open::add);
        return open;
    }

    /** The depth a wreck that is not on record was last seen at: an older world's. */
    private static int lastDepth(MinecraftServer server, UUID pod) {
        Optional<GlobalPos> at = Hangar.wreckPosition(server, pod);
        ServerLevel level = at.map(GlobalPos::dimension).map(server::getLevel).orElse(null);
        return level == null ? 0 : depthOf(level, at.orElseThrow().pos());
    }

    /** The depth that prices the loaded wreck {@code pod} of a crew. */
    static int depthOf(MinecraftServer server, PodEntity pod) {
        return LostPods.readable(server)
                .flatMap(lost -> lost.of(pod.getUUID()))
                .map(LostPods.Lost::depth)
                .orElseGet(() -> lastDepth(server, pod.getUUID()));
    }

    /** Where the wreck {@code pod} lies, as seen from the console at {@code console}; empty when that is unknown. */
    static Optional<HangarView.Lies> lies(MinecraftServer server, UUID pod, BlockPos console) {
        return Hangar.wreckPosition(server, pod).flatMap(at -> {
            ServerLevel level = server.getLevel(at.dimension());
            return level == null
                    ? Optional.empty()
                    : Optional.of(new HangarView.Lies(
                            at.pos().getX(),
                            at.pos().getZ(),
                            depthOf(level, at.pos()),
                            level == server.overworld() && Hangar.isHome(console, Vec3.atBottomCenterOf(at.pos()))));
        });
    }

    /** Takes back the first press of {@code player}: their next is a first press again. */
    static Optional<Component> cancel(ServerPlayer player) {
        ARMED.forget(player.getUUID());
        return Optional.empty();
    }

    /** Takes {@link #say}'s line off the page of {@code player}. */
    static void unsay(ServerPlayer player) {
        DONE.remove(player.getUUID());
    }

    /** Forgets a first press for {@code pod}: restored and lost again, it needs two presses anew. */
    static void disarm(UUID pod) {
        ARMED.disarm(pod);
        Scrap.disarm(pod);
    }

    /** Makes {@code player}'s first press {@code ticks} older, as if they had waited. */
    // test-seam: a test that works within one tick stands in for the wait before the second press
    public static void ageArming(UUID player, long ticks) {
        ARMED.age(player, ticks);
    }

    /** The first press that {@code player} may still confirm, for one of {@code open}. */
    static Optional<HangarView.Asked> asked(UUID player, List<LostPods.Lost> open, long now) {
        return ARMED.of(player, now)
                .filter(first -> open.stream().anyMatch(pod -> first.asksFor(pod.pod(), pod.depth())))
                .map(first -> first.asked(now));
    }

    private static Optional<Component> refuse(String reason) {
        return Optional.of(Component.translatable("deepcharter.hangar.refusal." + reason));
    }

    /**
     * One press. A plain one arms, and the console then shows the amount, the depth it comes from and what is lost; the
     * confirming one, inside the window, gives the pod up. Only a loss on record can be: a working pod that is merely
     * stuck cannot, so no one gives a pod up to skip the way home. Everything that can refuse comes before the debt.
     */
    static Optional<Component> press(TerminalAction.Context context, boolean confirm) {
        MinecraftServer server = context.server();
        // As Scrap.press: a refused first press keeps no earlier news.
        if (!confirm) {
            unsay(context.player());
        }
        Optional<HangarData> hangar = HangarData.readable(server);
        Optional<LostPods> lost = LostPods.readable(server);
        if (hangar.isEmpty() || lost.isEmpty()) {
            return refuse("unreadable");
        }
        HangarData data = hangar.get();
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        ServerPlayer player = context.player();
        Optional<UUID> named = context.args().read(HangarTerminal.POD_KEY, UUIDUtil.CODEC);
        Optional<LostPods.Lost> found = open(server, data, lost.get(), charter.id(), player.getUUID()).stream()
                .filter(pod -> named.filter(pod.pod()::equals).isPresent())
                .findFirst();
        if (found.isEmpty()) {
            Optional<HangarData.Slot> slot = named.flatMap(data::slotHolding);
            if (slot.isEmpty()) {
                return Optional.of(named.map(LISTED::get)
                        .map(name -> Component.translatable("deepcharter.hangar.refusal.write_off_gone_named", name))
                        .orElseGet(() -> Component.translatable("deepcharter.hangar.refusal.write_off_gone")));
            }
            return refuse(slot.get().player().equals(player.getUUID()) ? "write_off_works" : "write_off_members");
        }
        LostPods.Lost pod = found.get();
        boolean ownMole = data.slotHolding(pod.pod()).isPresent();
        Optional<PodEntity> wreck = Hangar.podOf(server, pod.pod());
        if (wreck.filter(Wrecks::isKnownToWork).isPresent()) {
            works(server, data, pod.pod());
            return refuse("write_off_works");
        }
        // It destroys what the wreck holds, so one it cannot read is refused before the first press.
        if (wreck.filter(Wrecks::holdsUnreadable).isPresent()) {
            return refuse("wreck_unreadable");
        }
        // A crew's pod with the pack of a pilot who is away is kept, given up, until they are back.
        boolean packWaits = wreck.filter(held -> Wrecks.packHasNoRecipient(
                        server, held, ownMole ? Optional.of(player.getUUID()) : Optional.empty()))
                .isPresent();
        if (ownMole && packWaits) {
            return refuse("pack_owner_away");
        }
        long now = server.overworld().getGameTime();
        long price = HangarPrices.writeOff(pod.depth());
        Optional<TwoPress.Armed> armed =
                ARMED.of(player.getUUID(), now).filter(first -> first.pod().equals(pod.pod()));
        if (confirm
                && armed.filter(first -> !first.asksFor(pod.pod(), pod.depth())).isPresent()) {
            ARMED.arm(player.getUUID(), pod.pod(), pod.depth(), now);
            return Optional.of(Component.translatable(
                    "deepcharter.hangar.refusal.write_off_sunk", pod.depth(), Money.format(price)));
        }
        if (!confirm || armed.isEmpty()) {
            ARMED.arm(player.getUUID(), pod.pod(), pod.depth(), now);
            DONE.remove(player.getUUID());
            player.sendOverlayMessage(Component.translatable(
                    "deepcharter.hangar.write_off_armed", HangarView.ARM_WINDOW_TICKS / TICKS_PER_SECOND));
            return Optional.empty();
        }
        if (armed.get().tooSoon(now)) {
            return Optional.empty();
        }
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (anchor.isEmpty()) {
            return refuse("no_bay");
        }
        if (!Serials.get(server).isReadable()) {
            return refuse("serials_unreadable");
        }
        // The one thing that refuses a debt.
        if (Charters.readableFind(server, charter.id()).isEmpty()) {
            return Optional.of(CharterRefusal.NO_SUCH_CHARTER.message());
        }
        Optional<Hangar.Place> place = Hangar.barePlace(
                server,
                data,
                anchor.get(),
                pod.chassis(),
                standing -> !packWaits && standing.getUUID().equals(pod.pod()));
        if (place.isEmpty()) {
            return refuse(Hangar.bayFullKey("bay_full_pod", server.overworld(), anchor.get(), pod.chassis()));
        }
        // The pod enters the world before the debt, so a world that refuses it costs nothing.
        Optional<PodEntity> made = Pods.spawn(
                server.overworld(),
                PodRegistry.typeOf(pod.chassis()),
                EntitySpawnReason.TRIGGERED,
                PodReason.ISSUED,
                spawned -> {
                    spawned.setPos(place.get().at());
                    PodComponents.register(spawned, charter.id());
                    PodFuel.fillTank(spawned);
                });
        if (made.isEmpty()) {
            return refuse("pod_failed");
        }
        Optional<CharterRefusal> refusal =
                Charters.borrow(server, charter.id(), HangarPrices.WRITE_OFF.price(pod.depth()));
        if (refusal.isPresent()) {
            throw new IllegalStateException("a write-off's debt was refused: " + refusal.get());
        }
        ARMED.forget(player.getUUID());
        Hangar.destroyWreck(server, data, pod.pod(), ownMole ? Optional.of(player.getUUID()) : Optional.empty());
        lost.get().forget(pod.pod());
        ProspectorTrail.ended(server, pod.pod());
        HangarEvents.LOSS_PAID.invoker().onLossPaid(server, pod.pod(), HangarEvents.WayBack.GIVEN_UP, price);
        if (ownMole) {
            data.release(pod.pod());
            MoleIssue.replaced(server, data, charter, player, made.get());
        }
        String bare = PodComponents.registration(made.get()).orElseThrow().serial();
        Component given = name(pod);
        boolean inBay = place.get().inBay();
        say(
                server,
                player,
                Component.translatable(
                        inBay
                                ? "screen.deepcharter.hangar.write_off.done"
                                : "screen.deepcharter.hangar.write_off.done_before_bay",
                        given,
                        bare));
        player.sendOverlayMessage(Component.translatable("deepcharter.hangar.written_off", Money.format(price)));
        SoundPackets.playTo(player, DeepSound.UI_PURCHASE);
        tellCrew(server, player, charter.id(), given, pod.depth(), price, bare, inBay);
        return Optional.empty();
    }

    /** One line to every member online: who gave which pod up, what the crew owes for it, and where the bare one is. */
    private static void tellCrew(
            MinecraftServer server,
            ServerPlayer player,
            CharterId id,
            Component given,
            int depth,
            long price,
            String bare,
            boolean inBay) {
        Charters.readableFind(server, id).ifPresent(charter -> {
            Component line = Component.translatable(
                    inBay && depth > 0
                            ? "deepcharter.hangar.gave_up"
                            : inBay
                                    ? "deepcharter.hangar.gave_up_above_ground"
                                    : depth > 0
                                            ? "deepcharter.hangar.gave_up_before_bay"
                                            : "deepcharter.hangar.gave_up_before_bay_above_ground",
                    player.getName(),
                    given,
                    depth,
                    Money.format(price),
                    Money.format(charter.debt()),
                    bare);
            charter.roster().stream()
                    .map(server.getPlayerList()::getPlayer)
                    .filter(Objects::nonNull)
                    .forEach(member -> member.sendSystemMessage(line));
        });
    }
}
