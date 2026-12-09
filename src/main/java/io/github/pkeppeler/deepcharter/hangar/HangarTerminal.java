package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.sound.SoundPackets;
import io.github.pkeppeler.deepcharter.terminal.PodPick;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeatures;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The hangar console: a terminal of its own, repaired by the four {@link HangarParts} (which repairs the founding Mole, see
 * {@link Hangar}), and then the place to assemble a player's one Mole ({@link #ASSEMBLE_MOLE}), to restore a wreck
 * ({@link #RESTORE_WRECK}) or scrap one ({@link #SCRAP_WRECK}), to write off a wreck that cannot be reached
 * ({@link #WRITE_OFF}), to move a charter's parts to its bigger pod ({@link #MOVE_PARTS}), and to paint a parked pod
 * ({@link #PAINT_POD}, #1601). Only the paint and the assembly take an argument, the paint's id and the crewmate the
 * Mole is for, which the server checks; every other action takes none, so the client sends nothing else the server must
 * trust. The console is a pod terminal ({@link PodPick}): the pod it paints is the one its pod switch names.
 *
 * <p>An action does every check, and everything that can throw or refuse, before it takes money or the catalyst: a refusal
 * changes nothing. The catalyst and money go last.
 */
public final class HangarTerminal {
    public static final Identifier ASSEMBLE_MOLE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "assemble_mole");
    public static final Identifier RESTORE_WRECK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "restore_wreck");
    public static final Identifier SCRAP_WRECK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scrap_wreck");
    public static final Identifier WRITE_OFF = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "write_off");
    public static final Identifier MOVE_PARTS = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "move_parts");
    public static final Identifier BUY_TUG = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "buy_tug");
    /** Paints the parked pod the console serves with the paint named by {@link #PAINT_KEY}. */
    public static final Identifier PAINT_POD = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "paint_pod");
    /** The paint's id ({@link HullPaint#id}), as a string. */
    public static final String PAINT_KEY = "paint";
    /**
     * The UUID, as a string, of the crewmate {@link #ASSEMBLE_MOLE} builds for (#1951); absent, it builds the presser's
     * own. The server checks it names an online crewmate with a free place.
     */
    public static final String FOR_KEY = "for";
    /**
     * The console's id is not {@code hangar}: the colony stands a terminal on the plinth of the anchor with the type's name, and the
     * hangar anchor is the bay, not a plinth. {@link Hangar} places the console beside the bay.
     */
    public static final TerminalType TYPE = TerminalTypes.register(
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hangar_console"), HangarParts.ALL);

    private static final int TICKS_PER_MINUTE = 1200;
    private static final int TICKS_PER_SECOND = 20;
    /** How long a first press on Write Off stays armed for the second, in ticks: thirty seconds. */
    private static final int ARM_WINDOW_TICKS = 600;
    /**
     * Players who pressed Write Off once, by the game time they did. Forgotten when the server stops; a lapsed one is
     * ignored.
     */
    private static final Map<UUID, Armed> ARMED = new HashMap<>();

    /** A first press on Write Off: the wreck it was for and the game time, so each wreck needs its own two presses. */
    private record Armed(UUID pod, long at) {}

    private HangarTerminal() {}

    /** Forgets a first press on Write Off for {@code pod}: restored and wrecked again, it needs two presses anew. */
    static void disarm(UUID pod) {
        ARMED.values().removeIf(armed -> armed.pod().equals(pod));
    }

    static void register() {
        TerminalActions.register(TYPE, ASSEMBLE_MOLE, HangarTerminal::assembleMole);
        TerminalActions.register(TYPE, RESTORE_WRECK, HangarTerminal::restoreWreck);
        TerminalActions.register(TYPE, SCRAP_WRECK, HangarTerminal::scrapWreck);
        TerminalActions.register(TYPE, WRITE_OFF, HangarTerminal::writeOff);
        TerminalActions.register(TYPE, MOVE_PARTS, HangarTerminal::moveParts);
        TerminalActions.register(TYPE, BUY_TUG, HangarTerminal::buyTug);
        TerminalActions.register(TYPE, PAINT_POD, HangarTerminal::paintPod);
        PodPick.register(TYPE);
        TerminalWares.register(
                TYPE, ASSEMBLE_MOLE, ware(ASSEMBLE_MOLE), "screen.deepcharter.hangar.about.assemble_mole");
        TerminalWares.register(
                TYPE, RESTORE_WRECK, ware(RESTORE_WRECK), "screen.deepcharter.hangar.about.restore_wreck");
        TerminalWares.register(TYPE, WRITE_OFF, ware(WRITE_OFF), "screen.deepcharter.hangar.about.write_off");
        TerminalWares.register(TYPE, BUY_TUG, ware(BUY_TUG), "screen.deepcharter.hangar.about.buy_tug");
        TerminalWares.register(TYPE, PAINT_POD, ware(PAINT_POD), "screen.deepcharter.hangar.about.paint_pod");
        TerminalFeatures.register(TYPE, HangarView.STREAM_CODEC, HangarTerminal::view);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ARMED.clear());
    }

    /** The ware id of a row that one action sells. */
    public static String ware(Identifier action) {
        return action.getPath();
    }

    /**
     * The state of the viewing player's Mole. Never throws: unreadable records show none.
     */
    public static HangarView view(
            MinecraftServer server, ServerPlayer player, Optional<Charter> charter, BlockPos pos) {
        Optional<HangarData> data = HangarData.readable(server);
        HangarView.PaintOffer paint = charter.isEmpty()
                ? HangarView.PaintOffer.NO_POD
                : PodPick.served(player, pos, charter)
                        .map(pod -> paintOffer(pod, charter.get()))
                        .orElse(HangarView.PaintOffer.NO_POD);
        if (data.isEmpty() || charter.isEmpty()) {
            return HangarView.noMole(paint);
        }
        Optional<HangarData.Slot> slot = data.get().slotOf(player.getUUID());
        long now = server.overworld().getGameTime();
        List<HangarView.Crewmate> crewmates = charter.get().roster().stream()
                .filter(member -> !member.equals(player.getUUID()))
                .flatMap(member -> crewmate(server, data.get(), member).stream())
                .map(mate ->
                        new HangarView.Crewmate(mate.getUUID(), mate.getName().getString()))
                .toList();
        return new HangarView(
                slot.map(held -> held.writeOffDue().isPresent()
                                ? HangarView.MoleState.WRITING_OFF
                                : held.wrecked() ? HangarView.MoleState.WRECKED : HangarView.MoleState.WORKING)
                        .orElse(HangarView.MoleState.NONE),
                slot.flatMap(HangarData.Slot::writeOffDue)
                        .map(due -> (int) Math.max(0, Math.min(Integer.MAX_VALUE, due - now)))
                        .orElse(0),
                armedTicksLeft(player, slot, now),
                paint,
                crewmates);
    }

    /** {@code member} if they are online and hold no Mole place, so a crewmate may assemble one for them (#1951). */
    private static Optional<ServerPlayer> crewmate(MinecraftServer server, HangarData data, UUID member) {
        return Optional.ofNullable(server.getPlayerList().getPlayer(member))
                .filter(online -> data.slotOf(member).isEmpty());
    }

    /**
     * The write-off's wait in real minutes, the one unit every line about it uses: a Minecraft day is 24,000 ticks, 20
     * minutes.
     */
    static long writeOffMinutes(HangarTuning tuning) {
        return tuning.writeOffTicks() / TICKS_PER_MINUTE;
    }

    /**
     * The ticks left of the player's first press on Write Off, 0 unless their Mole is a wreck with no write-off filed.
     */
    private static int armedTicksLeft(ServerPlayer player, Optional<HangarData.Slot> slot, long now) {
        Armed armed = ARMED.get(player.getUUID());
        boolean wreckedUnfiled =
                slot.map(held -> held.wrecked() && held.writeOff().isEmpty()).orElse(false);
        return armed == null || !wreckedUnfiled || !slot.orElseThrow().pod().equals(armed.pod())
                ? 0
                : (int) Math.max(0, ARM_WINDOW_TICKS - (now - armed.at()));
    }

    /** The refusal while a write-off is filed, with the whole minutes left (#1769: the write-off left them blank). */
    private static Optional<Component> writingOff(MinecraftServer server, long due) {
        return refuse("mole_writing_off", minutesLeft(due, server.overworld().getGameTime()));
    }

    /** The minutes a filed write-off has left at {@code now}, rounded up, and never under 1. */
    public static long minutesLeft(long due, long now) {
        return Math.max(1, (due - now + TICKS_PER_MINUTE - 1) / TICKS_PER_MINUTE);
    }

    private static Optional<Component> refuse(String reason, Object... args) {
        return Optional.of(Component.translatable("deepcharter.hangar.refusal." + reason, args));
    }

    /** The refusal of an account short of {@code dollars}, the key named whole so the money gate reads its figure. */
    private static Optional<Component> refuseFunds(long dollars) {
        return Optional.of(
                Component.translatable("deepcharter.hangar.refusal.insufficient_funds", Money.format(dollars)));
    }

    /**
     * Assembles a Mole from the four {@link HangarParts} in the presser's pack, with no fee. It stands in a free place
     * in the bay, registered to the presser's charter, and holds a place until it is scrapped or written off
     * ({@link HangarData.Slot}): the presser's own, or with {@link #FOR_KEY} that of an online crewmate on the same
     * roster who holds none (#1951). One Mole a player stays the rule; a crewmate only fills a free place for another.
     */
    private static Optional<Component> assembleMole(TerminalAction.Context context) {
        MinecraftServer server = context.server();
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty()) {
            return refuse("unreadable");
        }
        if (!data.get().state().founded()) {
            return refuse("founding_pending");
        }
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (anchor.isEmpty()) {
            return refuse("no_bay");
        }
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        ServerPlayer player = context.player();
        Optional<String> named = context.args().getString(FOR_KEY);
        Optional<ServerPlayer> crewmate = Optional.empty();
        if (named.isPresent() && !named.get().equals(player.getUUID().toString())) {
            // One refusal covers a malformed UUID, a player off the roster and an offline crewmate: the console's list
            // was stale either way, and the fix is the same, pick another.
            Optional<ServerPlayer> online = parseUuid(named.get())
                    .filter(charter::onRoster)
                    .flatMap(id -> Optional.ofNullable(server.getPlayerList().getPlayer(id)));
            if (online.isEmpty()) {
                return refuse("crewmate_gone");
            }
            if (data.get().slotOf(online.get().getUUID()).isPresent()) {
                return refuse("crewmate_held", online.get().getName());
            }
            crewmate = online;
        }
        Optional<HangarData.Slot> held =
                crewmate.isPresent() ? Optional.empty() : data.get().slotOf(player.getUUID());
        if (held.isPresent()) {
            Optional<Long> due = held.get().writeOffDue();
            if (due.isPresent()) {
                return writingOff(server, due.get());
            }
            return refuse(held.get().wrecked() ? "mole_wrecked" : "mole_held");
        }
        for (Item part : HangarParts.ALL) {
            if (count(player.getInventory(), part) < 1) {
                return refuse("missing_parts");
            }
        }
        ServerLevel level = server.overworld();
        Optional<Vec3> slot = Hangar.freeSlot(level, anchor.get(), Chassis.MOLE);
        if (slot.isEmpty()) {
            return refuse("bay_full");
        }
        PodEntity pod = PodRegistry.POD.create(level, EntitySpawnReason.TRIGGERED);
        if (pod == null) {
            return refuse("pod_failed");
        }
        pod.setPos(slot.get());
        if (!Serials.get(server).isReadable()) {
            // No pod is registered without a serial: nothing has been taken yet.
            return refuse("serials_unreadable");
        }
        PodComponents.register(pod, charter.id());
        String serial = PodComponents.registration(pod).orElseThrow().serial();
        // The pod enters the world before the parts leave the pack, so a world that refuses it takes nothing.
        if (!level.addFreshEntity(pod)) {
            return refuse("pod_failed");
        }
        ServerPlayer owner = crewmate.orElse(player);
        data.get().claim(owner.getUUID(), pod.getUUID(), false);
        for (Item part : HangarParts.ALL) {
            take(player.getInventory(), part, 1);
        }
        if (crewmate.isEmpty()) {
            player.sendOverlayMessage(Component.translatable(
                    "deepcharter.hangar.assembled", pod.chassis().id().toUpperCase(Locale.ROOT), serial));
        } else {
            player.sendOverlayMessage(
                    Component.translatable("deepcharter.hangar.assembled_for", serial, owner.getName()));
            // Chat, not the action bar: the crewmate may be anywhere and should still find it when they look; the
            // console's own cue tells them to look.
            owner.sendSystemMessage(
                    Component.translatable("deepcharter.hangar.assembled_by", player.getName(), serial));
            SoundPackets.playTo(owner, DeepSound.UI_PURCHASE, SoundSource.PLAYERS);
        }
        return Optional.empty();
    }

    /** The UUID {@code text} spells, or empty: the client's argument is untrusted. */
    private static Optional<UUID> parseUuid(String text) {
        try {
            return Optional.of(UUID.fromString(text));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    /**
     * Sells a rescue tug (#1627, ADR 0129): a one-seat pod with no drill, full of fuel, standing in a free place in the
     * bay and registered to the player's charter. It holds no Mole place, so any member may buy one whatever their
     * Mole's state, but one at a time: the record goes when the tug docks or is lost ({@link Hangar}).
     */
    private static Optional<Component> buyTug(TerminalAction.Context context) {
        MinecraftServer server = context.server();
        Optional<BlockPos> anchor = Colony.anchor(server, ColonyAnchor.HANGAR);
        if (anchor.isEmpty()) {
            return refuse("no_bay");
        }
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty()) {
            return refuse("unreadable");
        }
        // One tug out for each member, so tugs cannot fill the bay and lock out a Mole.
        if (data.get().tugOf(context.player().getUUID()).isPresent()) {
            return refuse("tug_out");
        }
        long price = HangarTuning.DEFAULT.tugPrice();
        if (charter.account() < price) {
            return refuseFunds(price);
        }
        ServerLevel level = server.overworld();
        Optional<Vec3> slot = Hangar.freeSlot(level, anchor.get(), Chassis.TUG);
        if (slot.isEmpty()) {
            return refuse("bay_full_tug");
        }
        PodEntity tug = PodRegistry.TUG.create(level, EntitySpawnReason.TRIGGERED);
        if (tug == null) {
            return refuse("pod_failed");
        }
        tug.setPos(slot.get());
        if (!Serials.get(server).isReadable()) {
            return refuse("serials_unreadable");
        }
        PodComponents.register(tug, charter.id());
        // The tug enters the world before the money leaves the account, so a world that refuses it takes nothing.
        if (!level.addFreshEntity(tug)) {
            return refuse("pod_failed");
        }
        Optional<CharterRefusal> refusal = Charters.spend(server, charter.id(), price);
        if (refusal.isPresent()) {
            tug.discard();
            throw new IllegalStateException("a tug that passed the funds check was refused: " + refusal.get());
        }
        data.get().holdTug(context.player().getUUID(), tug.getUUID());
        context.player()
                .sendOverlayMessage(Component.translatable(
                        "deepcharter.hangar.tug_bought",
                        PodComponents.registration(tug).orElseThrow().serial(),
                        Money.format(price)));
        return Optional.empty();
    }

    /**
     * Paints the parked pod the console serves with the paint the player picked (#1601): the pod's first pick is free,
     * a repaint costs {@link HangarTuning#repaintPrice}. Only a working pod of the player's charter takes paint: an
     * unowned pod wears none, and a wreck's weathered texture is never painted.
     */
    private static Optional<Component> paintPod(TerminalAction.Context context) {
        Optional<HullPaint> paint = context.args().getString(PAINT_KEY).flatMap(HullPaint::byId);
        if (paint.isEmpty()) {
            return refuse("no_such_paint");
        }
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        Optional<PodEntity> served = PodPick.served(context.player(), context.pos(), context.charter());
        if (served.isEmpty()) {
            return refuse("paint_no_pod");
        }
        PodEntity pod = served.get();
        HangarView.PaintOffer offer = paintOffer(pod, charter);
        switch (offer) {
            case NO_POD -> throw new IllegalStateException("a served pod is never offered as no pod");
            case UNREGISTERED -> {
                return refuse("paint_unregistered");
            }
            case WRECK -> {
                return refuse("paint_wreck");
            }
            case UNREADABLE -> {
                return refuse("coat_unreadable");
            }
            case FREE, REPAINT -> {}
        }
        String serial = PodComponents.registration(pod).orElseThrow().serial();
        if (PodCoat.paintOf(pod).equals(paint)) {
            return refuse(
                    "paint_same", serial, Component.translatable(paint.get().nameKey()));
        }
        long price = offer == HangarView.PaintOffer.FREE ? 0 : HangarTuning.DEFAULT.repaintPrice();
        if (charter.account() < price) {
            return refuseFunds(price);
        }
        if (price > 0) {
            Optional<CharterRefusal> refusal = Charters.spend(context.server(), charter.id(), price);
            if (refusal.isPresent()) {
                throw new IllegalStateException("a repaint that passed the funds check was refused: " + refusal.get());
            }
        }
        PodCoat.paint(pod, paint.get());
        context.player()
                .sendOverlayMessage(
                        price == 0
                                ? Component.translatable(
                                        "deepcharter.hangar.painted_free",
                                        serial,
                                        Component.translatable(paint.get().nameKey()))
                                : Component.translatable(
                                        "deepcharter.hangar.painted",
                                        serial,
                                        Component.translatable(paint.get().nameKey()),
                                        Money.format(price)));
        return Optional.empty();
    }

    /**
     * What a pick would do to {@code pod} for {@code charter}: only a working pod registered to the charter takes
     * paint. A parked pod the charter may use is its own or unowned ({@code PodComponents.mayAccess}), so a registered
     * one is its own. Never throws.
     */
    private static HangarView.PaintOffer paintOffer(PodEntity pod, Charter charter) {
        boolean ours = PodComponents.registration(pod)
                .map(registration -> registration.owner().equals(charter.id()))
                .orElse(false);
        if (!ours) {
            return HangarView.PaintOffer.UNREGISTERED;
        }
        if (Wrecks.isWreck(pod)) {
            return HangarView.PaintOffer.WRECK;
        }
        if (Versioned.readable(pod, PodCoat.COAT).isEmpty()) {
            return HangarView.PaintOffer.UNREADABLE;
        }
        return PodCoat.firstPickFree(pod) ? HangarView.PaintOffer.FREE : HangarView.PaintOffer.REPAINT;
    }

    /**
     * Every wreck in reach of the console, the nearest first, except the founding Mole before it is repaired. Scrap and
     * restore both take the first one the charter may use: the player names no wreck, so the client sends nothing the
     * server must trust.
     */
    private static List<PodEntity> wrecksInReach(TerminalAction.Context context, HangarData data, HangarTuning tuning) {
        Vec3 console = Vec3.atCenterOf(context.pos());
        // entity-query: wreckRadius round the console the player stands within reach of is within 30 blocks of the
        // player, which tick at the lowest simulation distance (EntityQueryAuditTest measures it); a miss refuses
        // before anything is spent
        return context
                .player()
                .level()
                .getEntitiesOfClass(PodEntity.class, new AABB(context.pos()).inflate(tuning.wreckRadius()))
                .stream()
                .filter(pod -> Wrecks.isWreck(pod)
                        && !Hangar.isUnrepairedDerelict(data, pod)
                        && pod.position().distanceTo(console) <= tuning.wreckRadius())
                .sorted(Comparator.comparingDouble(pod -> pod.position().distanceToSqr(console)))
                .toList();
    }

    /** The reason, as a refusal, that none of {@code inReach} is the charter's to use; empty when one is. */
    private static Optional<Component> unusable(List<PodEntity> inReach, Optional<Charter> charter) {
        if (inReach.isEmpty()) {
            return refuse("no_wreck");
        }
        if (inReach.stream().noneMatch(pod -> PodComponents.mayAccess(pod, charter))) {
            return PodComponents.registration(inReach.getFirst())
                    .map(registration -> refuse("not_your_wreck", registration.serial()))
                    .orElseGet(() -> refuse("wreck_unreadable"));
        }
        return Optional.empty();
    }

    /**
     * Scraps the nearest wreck of the charter in reach of the console, for no money: the hold's contents, and what its
     * strongbox kept (#1878), go to the player's pack (what does not fit drops at their feet), the fitted parts drop
     * as items at the wreck, and the pod is gone. If it held a player's Mole place, the place is free. Only a wreck
     * the charter owns can be scrapped, so a wreck nobody owns is restored first.
     */
    private static Optional<Component> scrapWreck(TerminalAction.Context context) {
        MinecraftServer server = context.server();
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty()) {
            return refuse("unreadable");
        }
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        List<PodEntity> inReach = wrecksInReach(context, data.get(), HangarTuning.DEFAULT);
        Optional<Component> refusal = unusable(inReach, Optional.of(charter));
        if (refusal.isPresent()) {
            return refusal;
        }
        // Only registered wrecks the charter may use count, so a nearer wreck nobody owns never blocks the scrap of one
        // that is owned.
        List<PodEntity> owned = inReach.stream()
                .filter(pod -> PodComponents.registration(pod).isPresent()
                        && PodComponents.mayAccess(pod, Optional.of(charter)))
                .toList();
        if (owned.isEmpty()) {
            return refuse("no_scrappable_wreck");
        }
        UUID caller = context.player().getUUID();
        // The caller's own Mole first, wherever it lies among the wrecks in reach; otherwise the nearest wreck that
        // holds no member's place, or that the Director may scrap as a fallback.
        PodEntity wreck = owned.stream()
                .filter(pod -> data.get()
                        .slotHolding(pod.getUUID())
                        .map(held -> held.player().equals(caller))
                        .orElse(false))
                .findFirst()
                .or(() -> owned.stream()
                        .filter(pod -> data.get()
                                .slotHolding(pod.getUUID())
                                .map(held -> charter.isDirector(caller))
                                .orElse(true))
                        .findFirst())
                .orElse(null);
        if (wreck == null) {
            return refuse("not_your_place");
        }
        // The scrap ends the wreck with whatever it still holds, so a hold, strongbox or pack it cannot read waits.
        if (Wrecks.holdsUnreadable(wreck)) {
            return refuse("wreck_unreadable");
        }
        // The pack stays in the wreck until its pilot or the Mole's owner is online to be handed it.
        if (Wrecks.packHasNoRecipient(
                server, wreck, data.get().slotHolding(wreck.getUUID()).map(HangarData.Slot::player))) {
            return refuse("pack_owner_away");
        }
        for (ComponentTrack track : ComponentTrack.values()) {
            PodComponents.partOf(wreck, track)
                    .ifPresent(label -> wreck.level()
                            .addFreshEntity(new ItemEntity(
                                    wreck.level(),
                                    wreck.getX(),
                                    wreck.getY() + wreck.getBbHeight(),
                                    wreck.getZ(),
                                    ComponentItems.stackOf(track, label))));
        }
        handBackPack(server, data.get(), wreck);
        Wrecks.salvage(context.player(), wreck);
        // What a strongbox kept (its pod had no owner when it went down, #1878) goes with the hold, to the scrapper.
        for (ItemStack kept : PodStrongbox.takeAll(wreck)) {
            if (!context.player().getInventory().add(kept)) {
                context.player().spawnAtLocation(context.player().level(), kept);
            }
        }
        Hangar.cancelWriteOff(server, data.get(), wreck.getUUID());
        data.get().release(wreck.getUUID());
        wreck.discard();
        context.player().sendOverlayMessage(Component.translatable("deepcharter.hangar.scrapped"));
        return Optional.empty();
    }

    /**
     * Files a write-off of the player's own wreck, wherever it lies: for a wreck that cannot be reached (lava, the
     * void). It costs {@link HangarTuning#writeOffCost} from the charter's account now. One in-game day later the place
     * is free and the wreck is destroyed with its parts and cargo ({@code Hangar.settleWriteOffs}). Only a recorded
     * wreck can be written off: a working Mole that is merely stuck cannot, so no one writes a pod off to skip the way
     * home. A loaded wreck that holds data this build cannot read is refused (#2118); one that is not loaded files, and
     * a due write-off waits while its wreck is found unreadable ({@code Hangar.settleWriteOffs}).
     */
    private static Optional<Component> writeOff(TerminalAction.Context context) {
        MinecraftServer server = context.server();
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty()) {
            return refuse("unreadable");
        }
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        Optional<HangarData.Slot> held = data.get().slotOf(context.player().getUUID());
        if (held.isEmpty()) {
            return refuse("no_mole");
        }
        Optional<Long> due = held.get().writeOffDue();
        if (due.isPresent()) {
            return writingOff(server, due.get());
        }
        if (!held.get().wrecked()) {
            return refuse("mole_not_wrecked");
        }
        // A write-off destroys what the wreck holds, so one it cannot read is refused before the arming press.
        if (Hangar.podOf(server, held.get().pod())
                .filter(Wrecks::holdsUnreadable)
                .isPresent()) {
            return refuse("wreck_unreadable");
        }
        long cost = HangarTuning.DEFAULT.writeOffCost();
        if (charter.account() < cost) {
            return refuseFunds(cost);
        }
        // Press once to arm, with the terms in full; press again within the window to file.
        long now = server.overworld().getGameTime();
        Armed armed = ARMED.get(context.player().getUUID());
        if (armed == null || !armed.pod().equals(held.get().pod()) || now - armed.at() > ARM_WINDOW_TICKS) {
            ARMED.put(context.player().getUUID(), new Armed(held.get().pod(), now));
            // The terms are on the console's screen while it is armed; this line only says it is.
            context.player()
                    .sendOverlayMessage(Component.translatable(
                            "deepcharter.hangar.write_off_armed", ARM_WINDOW_TICKS / TICKS_PER_SECOND));
            return Optional.empty();
        }
        ARMED.remove(context.player().getUUID());
        Optional<CharterRefusal> refusal = Charters.spend(server, charter.id(), cost);
        if (refusal.isPresent()) {
            throw new IllegalStateException("a write-off that passed the funds check was refused: " + refusal.get());
        }
        data.get()
                .fileWriteOff(
                        held.get().pod(),
                        new HangarData.WriteOff(
                                now + HangarTuning.DEFAULT.writeOffTicks(), Optional.of(charter.id()), cost));
        context.player()
                .sendOverlayMessage(Component.translatable(
                        "deepcharter.hangar.write_off_filed",
                        Money.format(cost),
                        writeOffMinutes(HangarTuning.DEFAULT)));
        return Optional.empty();
    }

    /**
     * Moves the charter's parts to its bigger pod (#1681, SPEC section 7: parts move over when you change chassis).
     * Exactly two of the charter's working pods must stand parked in reach of the console, with nobody aboard, on
     * chassis of different caps: the parts go from the smaller to the bigger. The player names no pod, so the client
     * sends nothing the server must trust. Each track's better part ends on the bigger pod and the one it displaces
     * goes back to the smaller ({@link PodComponents#moveBetterParts}): nothing drops and nothing costs money.
     */
    private static Optional<Component> moveParts(TerminalAction.Context context) {
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        Vec3 console = Vec3.atCenterOf(context.pos());
        double radius = HangarTuning.DEFAULT.wreckRadius();
        int reach = (int) radius;
        // entity-query: the player stands within reach of the console, so the wreckRadius (24 blocks) round it lies
        // within the entity-ticking distance round the player, which EntityQueryAuditTest measures; a miss refuses
        // before anything moves
        List<PodEntity> owned =
                context
                        .player()
                        .level()
                        .getEntitiesOfClass(PodEntity.class, new AABB(context.pos()).inflate(radius))
                        .stream()
                        // A pod whose components cannot be read shows no registration, so it never counts. A tug takes
                        // a tank only and is used up at the dock, so it is no pod to move parts to or from.
                        .filter(pod -> !pod.chassis().isTug()
                                && pod.position().distanceTo(console) <= radius
                                && PodComponents.registration(pod)
                                        .map(registration ->
                                                registration.owner().equals(charter.id()))
                                        .orElse(false))
                        .toList();
        List<PodEntity> parked = owned.stream()
                .filter(pod -> !Wrecks.isWreck(pod) && !pod.isVehicle())
                .toList();
        if (parked.size() > 2) {
            return refuse("move_too_many", parked.size(), reach);
        }
        if (parked.size() < 2) {
            // Say why a pod of the charter in reach did not count, so the player knows what to fix.
            MutableComponent refusal =
                    Component.translatable("deepcharter.hangar.refusal.move_needs_two", parked.size(), reach);
            long wrecked = owned.stream().filter(Wrecks::isWreck).count();
            long aboard = owned.stream()
                    .filter(pod -> !Wrecks.isWreck(pod) && pod.isVehicle())
                    .count();
            if (aboard > 0) {
                refusal.append(Component.translatable("deepcharter.hangar.refusal.move_aboard", aboard));
            }
            if (wrecked > 0) {
                refusal.append(Component.translatable("deepcharter.hangar.refusal.move_wrecked", wrecked));
            }
            return Optional.of(refusal);
        }
        PodEntity first = parked.get(0);
        PodEntity second = parked.get(1);
        if (first.chassis().tierCap() == second.chassis().tierCap()) {
            return refuse("move_same_cap");
        }
        boolean upward = first.chassis().tierCap() < second.chassis().tierCap();
        PodEntity from = upward ? first : second;
        PodEntity to = upward ? second : first;
        String fromSerial = PodComponents.registration(from).orElseThrow().serial();
        String toSerial = PodComponents.registration(to).orElseThrow().serial();
        List<PodComponents.Moved> moved = PodComponents.moveBetterParts(from, to, charter.id());
        if (moved.isEmpty()) {
            return refuse("move_nothing", toSerial, fromSerial);
        }
        // A part held to a cap counts on either pod: one that came back can be over the smaller cap too. Each pod's
        // screen marks which parts; naming them in chat covered this line on a small GUI.
        long capped = 0;
        for (PodComponents.Moved move : moved) {
            if (heldToCap(move.part(), to, charter)) {
                capped++;
            }
            if (move.displaced().filter(own -> heldToCap(own, from, charter)).isPresent()) {
                capped++;
            }
        }
        MutableComponent line = Component.translatable("deepcharter.hangar.moved", parts(moved.size()), toSerial);
        long back = moved.stream().filter(move -> move.displaced().isPresent()).count();
        if (back > 0) {
            line.append(Component.translatable("deepcharter.hangar.moved.back", back));
        }
        if (capped > 0) {
            line.append(Component.translatable("deepcharter.hangar.moved.capped", capped));
        }
        // action-bar: deepcharter.hangar.moved deepcharter.hangar.moved.back deepcharter.hangar.moved.capped
        context.player().sendOverlayMessage(line);
        // A strongbox moves as a part, but what is in its slots stays in the pod it left (#1878): say so, in chat, as
        // the line names no part.
        boolean strongboxMoved = moved.stream().anyMatch(move -> move.track() == ComponentTrack.STRONGBOX);
        if (strongboxMoved
                && PodStrongbox.readable(from)
                        .filter(PodStrongbox::holdsAnything)
                        .isPresent()) {
            context.player()
                    .sendSystemMessage(Component.translatable("deepcharter.hangar.moved.strongbox_kept", fromSerial));
        }
        return Optional.empty();
    }

    /** "1 part" or "N parts". */
    private static Component parts(int count) {
        return count == 1
                ? Component.translatable("deepcharter.hangar.parts.one")
                : Component.translatable("deepcharter.hangar.parts.many", count);
    }

    /** True when {@code part}, now on {@code pod}, works held to its cap; another charter's part does not work. */
    private static boolean heldToCap(PartLabel part, PodEntity pod, Charter charter) {
        return part.tier() > pod.chassis().tierCap() && part.charter().equals(charter.id());
    }

    /**
     * Gives the wreck's pack back to its pilots, or the Mole's owner for a pilot who is away, and tells each player who
     * got stacks.
     */
    private static void handBackPack(MinecraftServer server, HangarData data, PodEntity wreck) {
        Wrecks.returnPack(server, wreck, data.slotHolding(wreck.getUUID()).map(HangarData.Slot::player))
                .forEach((id, count) -> {
                    ServerPlayer recipient = server.getPlayerList().getPlayer(id);
                    if (recipient != null) {
                        recipient.sendSystemMessage(Component.translatable("deepcharter.hangar.pack_returned", count));
                    }
                });
    }

    /** Restores the nearest wreck in reach of the console that the charter may access, for money and the catalyst. */
    private static Optional<Component> restoreWreck(TerminalAction.Context context) {
        MinecraftServer server = context.server();
        HangarTuning tuning = HangarTuning.DEFAULT;
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty()) {
            return refuse("unreadable");
        }
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        ServerPlayer player = context.player();
        List<PodEntity> inReach = wrecksInReach(context, data.get(), tuning);
        Optional<Component> unusable = unusable(inReach, Optional.of(charter));
        if (unusable.isPresent()) {
            return unusable;
        }
        PodEntity wreck = inReach.stream()
                .filter(pod -> PodComponents.mayAccess(pod, Optional.of(charter)))
                .findFirst()
                .orElseThrow();
        HangarTuning.RestoreCost cost = tuning.restoreCost(wreck.chassis());
        // A wreck nobody owns is registered to the charter that restores it. The lore wreck keeps its own serial; any
        // other takes one.
        boolean unowned = PodComponents.registration(wreck).isEmpty();
        boolean lore = PodComponents.isFamousProspector(wreck);
        if (unowned && !Serials.get(server).isReadable()) {
            return refuse("serials_unreadable");
        }
        if (unowned && lore && Serials.get(server).isFamousProspectorHeld()) {
            return refuse("serial_held", Serials.FAMOUS_PROSPECTOR);
        }
        // Only a chassis with a catalyst can be short of one: a Mole restore takes money alone (#1609). Short of both,
        // the refusal names both, so a player does not learn the second only after fixing the first.
        Optional<HangarTuning.Catalyst> catalyst = cost.catalyst();
        boolean moneyShort = charter.account() < cost.money();
        boolean catalystShort = catalyst.isPresent()
                && count(player.getInventory(), OreRegistry.item(catalyst.get().ore()))
                        < catalyst.get().count();
        // Each wreck says where its own free catalyst lies: the Prospector's bay's locker, the Badger's shrine (#2164).
        boolean shrine = wreck.chassis().equals(Chassis.BADGER);
        if (moneyShort && catalystShort) {
            return Optional.of(Component.translatable(
                    shrine
                            ? "deepcharter.hangar.refusal.missing_money_and_catalyst.badger"
                            : "deepcharter.hangar.refusal.missing_money_and_catalyst.prospector",
                    Money.format(cost.money()),
                    catalyst.get().count(),
                    oreName(catalyst.get())));
        }
        if (moneyShort) {
            return refuseFunds(cost.money());
        }
        if (catalystShort) {
            return refuse(
                    shrine ? "missing_catalyst.badger" : "missing_catalyst.prospector",
                    catalyst.get().count(),
                    oreName(catalyst.get()));
        }
        // A restore ends the wreck: a pack stack goes to its pilot or the holder, so wait for one of them.
        if (Wrecks.packHasNoRecipient(
                server, wreck, data.get().slotHolding(wreck.getUUID()).map(HangarData.Slot::player))) {
            return refuse("pack_owner_away");
        }
        try {
            Wrecks.restore(wreck, wreck.maxHull());
        } catch (IllegalStateException unreadable) {
            DeepCharter.LOGGER.error("Could not restore pod {}: {}", wreck.getUUID(), unreadable.getMessage());
            return refuse("restore_failed");
        }
        if (unowned) {
            if (lore) {
                PodComponents.registerLoreWreck(wreck, charter.id());
            } else {
                PodComponents.register(wreck, charter.id());
                // The name a wreck was given is the wreck's: the registration names the pod now.
                wreck.setCustomName(null);
            }
        }
        handBackPack(server, data.get(), wreck);
        catalyst.ifPresent(taken -> take(player.getInventory(), OreRegistry.item(taken.ore()), taken.count()));
        Optional<CharterRefusal> refusal = Charters.spend(server, charter.id(), cost.money());
        if (refusal.isPresent()) {
            throw new IllegalStateException("a restore that passed the funds check was refused: " + refusal.get());
        }
        player.sendOverlayMessage(catalyst.map(taken -> Component.translatable(
                        "deepcharter.hangar.restored_with", Money.format(cost.money()), taken.count(), oreName(taken)))
                .orElseGet(() -> Component.translatable("deepcharter.hangar.restored", Money.format(cost.money()))));
        cost.transmission().ifPresent(transmission -> Transmissions.fire(server, charter.id(), transmission));
        HangarEvents.RESTORED.invoker().onRestored(server, player, wreck);
        return Optional.empty();
    }

    private static String oreName(HangarTuning.Catalyst catalyst) {
        return OreRegistry.stack(catalyst.ore()).getHoverName().getString();
    }

    private static int count(Inventory inventory, Item item) {
        int total = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (inventory.getItem(slot).is(item)) {
                total += inventory.getItem(slot).getCount();
            }
        }
        return total;
    }

    /** Takes {@code amount} of {@code item}; the caller has checked that the inventory holds that many. */
    private static void take(Inventory inventory, Item item, int amount) {
        int left = amount;
        for (int slot = 0; slot < inventory.getContainerSize() && left > 0; slot++) {
            if (inventory.getItem(slot).is(item)) {
                left -= inventory.removeItem(slot, left).getCount();
            }
        }
        if (left > 0) {
            throw new IllegalStateException("the inventory held fewer than the " + amount + " that were counted");
        }
    }
}
