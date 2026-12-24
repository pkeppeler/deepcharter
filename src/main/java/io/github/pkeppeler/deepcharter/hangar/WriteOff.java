package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.market.DebtNotices;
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
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import io.github.pkeppeler.deepcharter.wreck.WreckSightings;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.ChunkPos;

/**
 * Giving up a lost pod at the hangar console, for debt priced by the depth it was lost at (#2419, ADR 0250): the wreck
 * goes with all on it, wherever it lies, and a bare pod of its kind comes at once. A player gives up their own Mole;
 * any member gives up a pod that is the crew's, which is one registered to the charter that holds no player's place.
 */
public final class WriteOff {
    /** The pod to give up, in the arguments of both presses. */
    public static final String POD_KEY = "pod";

    private static final int TICKS_PER_SECOND = 20;
    /** How often, in ticks, a loaded wreck's depth is looked at. */
    private static final int LOOK_TICKS = 10;

    private static final int LOOK_CHUNKS = 2;

    /** A first press: what it was for, at what depth, and the game time. */
    private record Armed(UUID pod, int depth, long at) {}

    /** The first press of each player. Forgotten when the server stops; a lapsed one is ignored. */
    private static final Map<UUID, Armed> ARMED = new HashMap<>();

    private WriteOff() {}

    static void register() {
        WreckEvents.WRECKED.register(WriteOff::note);
        PodEvents.AFTER_TICK.register(PodEvents.OBSERVE, pod -> {
            if (pod.tickCount % LOOK_TICKS == 0) {
                note(pod);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(WriteOff::loadUnknown);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ARMED.clear());
    }

    /** Records a loaded wreck of a crew at the depth it lies now. Cheap for every other pod. Never throws. */
    static void note(PodEntity pod) {
        if (!(pod.level() instanceof ServerLevel level) || !Wrecks.isWreck(pod)) {
            return;
        }
        MinecraftServer server = level.getServer();
        Optional<PodComponents.Registration> registration = PodComponents.registration(pod);
        // The first tow's wreck is the Company's.
        if (registration.isEmpty()
                || PodEvents.WRITTEN_OFF.invoker().isWrittenOff(pod)
                || TowJob.holds(server, pod.getUUID())) {
            return;
        }
        LostPods.readable(server)
                .ifPresent(lost ->
                        lost.put(lost(pod, registration.get().serial(), depthOf(level, pod.blockPosition()), false)));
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

    /**
     * A world saved before lost pods were recorded has a crew's wreck on its charter's books and where it was last
     * seen, but not what kind it is. Its chunk is asked for once, off the server thread, and its load records it.
     */
    private static void loadUnknown(MinecraftServer server) {
        Optional<LostPods> lost = LostPods.readable(server);
        Optional<HangarData> data = HangarData.readable(server);
        if (lost.isEmpty() || data.isEmpty()) {
            return;
        }
        data.get().state().held().stream()
                .flatMap(held -> held.pods().stream())
                .filter(pod ->
                        lost.get().of(pod).isEmpty() && !data.get().isCondemned(pod) && !TowJob.holds(server, pod))
                .forEach(pod -> WreckSightings.lastSeen(server, pod).ifPresent(seen -> {
                    ServerLevel level = server.getLevel(seen.dimension());
                    if (level != null) {
                        level.getChunkSource()
                                .addTicketWithRadius(
                                        TicketType.ENDER_PEARL, ChunkPos.containing(seen.pos()), LOOK_CHUNKS);
                    }
                }));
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

    /** Forgets a first press for {@code pod}: restored and lost again, it needs two presses anew. */
    static void disarm(UUID pod) {
        ARMED.values().removeIf(armed -> armed.pod().equals(pod));
    }

    /** Makes {@code player}'s first press {@code ticks} older, as if they had waited. */
    // test-seam: a test that works within one tick stands in for the wait before the second press
    public static void ageArming(UUID player, long ticks) {
        ARMED.computeIfPresent(player, (id, armed) -> new Armed(armed.pod(), armed.depth(), armed.at() - ticks));
    }

    /** The first press that {@code player} may still confirm, for one of {@code open}. */
    static Optional<HangarView.Asked> asked(UUID player, List<LostPods.Lost> open, long now) {
        return Optional.ofNullable(ARMED.get(player))
                .filter(armed -> open.stream().anyMatch(pod -> asksFor(armed, pod))
                        && now - armed.at() < HangarView.ARM_WINDOW_TICKS)
                .map(armed ->
                        new HangarView.Asked(armed.pod(), (int) (HangarView.ARM_WINDOW_TICKS - (now - armed.at()))));
    }

    /** A wreck that has sunk since costs more than was asked, so it is asked again. */
    private static boolean asksFor(Armed armed, LostPods.Lost pod) {
        return armed.pod().equals(pod.pod()) && armed.depth() == pod.depth();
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
        Optional<HangarData> hangar = HangarData.readable(server);
        Optional<LostPods> lost = LostPods.readable(server);
        if (hangar.isEmpty() || lost.isEmpty()) {
            return refuse("unreadable");
        }
        HangarData data = hangar.get();
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        ServerPlayer player = context.player();
        Optional<UUID> named = context.args().read(POD_KEY, UUIDUtil.CODEC);
        Optional<LostPods.Lost> found = open(server, data, lost.get(), charter.id(), player.getUUID()).stream()
                .filter(pod -> named.filter(pod.pod()::equals).isPresent())
                .findFirst();
        if (found.isEmpty()) {
            boolean works = data.slotOf(player.getUUID())
                    .filter(slot -> named.filter(slot.pod()::equals).isPresent())
                    .isPresent();
            return refuse(works ? "mole_not_wrecked" : "write_off_gone");
        }
        LostPods.Lost pod = found.get();
        boolean ownMole = data.slotHolding(pod.pod()).isPresent();
        Optional<PodEntity> wreck = Hangar.podOf(server, pod.pod());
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
        Armed armed = ARMED.get(player.getUUID());
        if (!confirm || armed == null || !asksFor(armed, pod) || now - armed.at() > HangarView.ARM_WINDOW_TICKS) {
            ARMED.put(player.getUUID(), new Armed(pod.pod(), pod.depth(), now));
            player.sendOverlayMessage(Component.translatable(
                    "deepcharter.hangar.write_off_armed", HangarView.ARM_WINDOW_TICKS / TICKS_PER_SECOND));
            return Optional.empty();
        }
        // The second click of a double click is not a confirmation.
        if (now - armed.at() < HangarView.CONFIRM_DELAY_TICKS) {
            return Optional.empty();
        }
        Optional<Component> bare = Optional.empty();
        if (!ownMole) {
            Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
            if (anchor.isEmpty()) {
                return refuse("no_bay");
            }
            if (!Serials.get(server).isReadable()) {
                return refuse("serials_unreadable");
            }
            Optional<Hangar.Place> place = Hangar.placeFor(
                    server.overworld(),
                    anchor.get(),
                    pod.chassis(),
                    standing -> !packWaits && standing.getUUID().equals(pod.pod()));
            if (place.isEmpty()) {
                return refuse("bay_full_pod");
            }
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
            bare = Optional.of(Component.translatable(
                    place.get().inBay() ? "deepcharter.hangar.bare_pod" : "deepcharter.hangar.bare_pod_before_bay",
                    PodComponents.registration(made.get()).orElseThrow().serial()));
        }
        ARMED.remove(player.getUUID());
        Optional<CharterRefusal> refusal =
                Charters.borrow(server, charter.id(), HangarPrices.WRITE_OFF.price(pod.depth()));
        if (refusal.isPresent()) {
            throw new IllegalStateException("a write-off's debt was refused: " + refusal.get());
        }
        long owed = HangarPrices.writeOff(pod.depth());
        if (!pod.gone()) {
            Hangar.destroyWreck(server, data, pod.pod(), ownMole ? Optional.of(player.getUUID()) : Optional.empty());
        }
        lost.get().forget(pod.pod());
        HangarEvents.LOSS_PAID.invoker().onLossPaid(server, pod.pod(), HangarEvents.WayBack.GIVEN_UP, owed);
        player.sendOverlayMessage(Component.translatable("deepcharter.hangar.written_off", Money.format(owed)));
        DebtNotices.tellBorrowed(server, player, charter, "write_off");
        SoundPackets.playTo(player, DeepSound.UI_PURCHASE);
        if (ownMole) {
            data.release(pod.pod());
            data.forgetIssue(player.getUUID());
            // With no place for it the bare Mole stays due, and the console or the next check brings it.
            MoleIssue.place(server, data, charter, player).ifPresent(why -> {
                if (why.equals("bay_full")) {
                    MoleIssue.tellBayFull(player);
                } else {
                    player.sendSystemMessage(Component.translatable("deepcharter.hangar.refusal." + why));
                }
            });
        }
        bare.ifPresent(line -> charter.roster().stream()
                .map(server.getPlayerList()::getPlayer)
                .filter(Objects::nonNull)
                .forEach(member -> member.sendSystemMessage(line)));
        return Optional.empty();
    }
}
