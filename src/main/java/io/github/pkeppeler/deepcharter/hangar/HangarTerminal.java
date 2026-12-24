package io.github.pkeppeler.deepcharter.hangar;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.economy.Price;
import io.github.pkeppeler.deepcharter.market.DebtNotices;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStores;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.records.Records;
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
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The hangar console: a terminal that needs the town's power, the place to buy a bare Mole when a player has none
 * ({@link #TAKE_MOLE}; the first is free, {@link MoleIssue}), to restore a wreck
 * ({@link #RESTORE_WRECK}) or scrap one ({@link #SCRAP_WRECK}), to write off a wreck that cannot be reached
 * ({@link #WRITE_OFF}), to move a charter's parts to its bigger pod ({@link #MOVE_PARTS}), and to paint a parked pod
 * ({@link #PAINT_POD}, #1601). Only the paint takes an argument, the paint's id, which the server checks; every other
 * action takes none, so the client sends nothing else the server must trust. The console is a pod terminal ({@link
 * PodPick}): the pod it paints is the one its pod switch names.
 *
 * <p>An action does every check, and everything that can throw or refuse, before it takes money or the catalyst: a refusal
 * changes nothing. The catalyst and money go last.
 *
 * <p>A rescue tug, a Mole restore and a new Mole are never refused for want of money: what the account cannot cover
 * goes on the charter's debt ({@code Charters.spendOnDebt}, #2196). A write-off goes on the debt whole ({@code
 * Charters.borrow}). Nothing else does.
 */
public final class HangarTerminal {
    public static final Identifier TAKE_MOLE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "take_mole");
    public static final Identifier RESTORE_WRECK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "restore_wreck");
    public static final Identifier SCRAP_WRECK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scrap_wreck");
    public static final Identifier WRITE_OFF = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "write_off");
    /** The second press of a write-off, sent only by a screen that shows the confirm label (#2217). */
    public static final Identifier CONFIRM_WRITE_OFF =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "confirm_write_off");

    public static final Identifier MOVE_PARTS = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "move_parts");
    public static final Identifier BUY_TUG = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "buy_tug");
    /** Paints the parked pod the console serves with the paint named by {@link #PAINT_KEY}. */
    public static final Identifier PAINT_POD = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "paint_pod");
    /** The paint's id ({@link HullPaint#id}), as a string. */
    public static final String PAINT_KEY = "paint";
    /**
     * The console's id is not {@code hangar}: the colony stands a terminal on the plinth of the anchor with the type's name, and the
     * hangar anchor is the bay, not a plinth. {@link Hangar} places the console beside the bay.
     */
    public static final TerminalType TYPE =
            TerminalTypes.register(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hangar_console"));

    private static final int TICKS_PER_SECOND = 20;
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

    /** Makes {@code player}'s armed write-off {@code ticks} older, as if they had waited. */
    // test-seam: a test that works within one tick stands in for the wait before the second press
    public static void ageArming(UUID player, long ticks) {
        ARMED.computeIfPresent(player, (id, armed) -> new Armed(armed.pod(), armed.at() - ticks));
    }

    static void register() {
        TerminalActions.register(TYPE, TAKE_MOLE, HangarTerminal::takeMole);
        TerminalActions.register(TYPE, RESTORE_WRECK, HangarTerminal::restoreWreck);
        TerminalActions.register(TYPE, SCRAP_WRECK, HangarTerminal::scrapWreck);
        TerminalActions.register(TYPE, WRITE_OFF, context -> writeOff(context, false));
        TerminalActions.register(TYPE, CONFIRM_WRITE_OFF, context -> writeOff(context, true));
        TerminalActions.register(TYPE, MOVE_PARTS, HangarTerminal::moveParts);
        TerminalActions.register(TYPE, BUY_TUG, HangarTerminal::buyTug);
        TerminalActions.register(TYPE, PAINT_POD, HangarTerminal::paintPod);
        TerminalActions.register(TYPE, TowJob.TAKE_JOB, TowJob::take);
        PodPick.register(TYPE);
        TerminalWares.register(TYPE, TAKE_MOLE, ware(TAKE_MOLE), "screen.deepcharter.hangar.about.take_mole");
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
        return new HangarView(
                moleState(server, data.get(), player.getUUID()),
                armedTicksLeft(player, slot, server.overworld().getGameTime()),
                paint,
                TowJob.view(server, charter.get()));
    }

    private static HangarView.MoleState moleState(MinecraftServer server, HangarData data, UUID player) {
        Optional<HangarData.Slot> slot = data.slotOf(player);
        if (slot.isEmpty()) {
            return data.isDue(player) ? HangarView.MoleState.DUE : HangarView.MoleState.NONE;
        }
        if (slot.get().wrecked()) {
            return HangarView.MoleState.WRECKED;
        }
        // Only a Mole that is loaded shows that it is dry: one far off reads as working.
        boolean dry = Hangar.podOf(server, slot.get().pod())
                .filter(pod -> pod.stranded() || pod.fuel() <= 0f)
                .isPresent();
        return dry ? HangarView.MoleState.DRY : HangarView.MoleState.WORKING;
    }

    /** The ticks left of the player's first press on Write Off, 0 unless their Mole is a wreck. */
    private static int armedTicksLeft(ServerPlayer player, Optional<HangarData.Slot> slot, long now) {
        Armed armed = ARMED.get(player.getUUID());
        boolean wrecked = slot.map(HangarData.Slot::wrecked).orElse(false);
        return armed == null || !wrecked || !slot.orElseThrow().pod().equals(armed.pod())
                ? 0
                : (int) Math.max(0, HangarView.ARM_WINDOW_TICKS - (now - armed.at()));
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
     * Puts a bare Mole in the bay for the presser, who must hold no place: free when they are due one ({@link
     * HangarData#isDue}, so a full bay is no loss), else for {@link HangarTuning#newMolePrice}, on debt for
     * what the account cannot cover.
     */
    private static Optional<Component> takeMole(TerminalAction.Context context) {
        MinecraftServer server = context.server();
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty()) {
            return refuse("unreadable");
        }
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        ServerPlayer player = context.player();
        Optional<HangarData.Slot> held = data.get().slotOf(player.getUUID());
        if (held.isPresent()) {
            return refuse(held.get().wrecked() ? "mole_wrecked" : "mole_held");
        }
        boolean free = data.get().isDue(player.getUUID());
        Optional<String> refused = MoleIssue.place(server, data.get(), charter, player);
        if (refused.isPresent()) {
            return refuse(refused.get());
        }
        // Only a Mole that cost money sounds bought (#2217).
        if (free) {
            SoundPackets.playTo(player, DeepSound.UI_CONFIRM);
        } else {
            buyOnDebt(server, player, charter, HangarPrices.NEW_MOLE.price(), "mole");
            SoundPackets.playTo(player, DeepSound.UI_PURCHASE);
        }
        return Optional.empty();
    }

    /**
     * Takes {@code price} from the charter, on debt for what its account cannot cover, and says what was borrowed.
     */
    private static void buyOnDebt(
            MinecraftServer server, ServerPlayer player, Charter charter, Price price, String what) {
        Optional<CharterRefusal> refusal = Charters.spendOnDebt(server, charter.id(), price);
        if (refusal.isPresent()) {
            throw new IllegalStateException("a purchase on debt was refused: " + refusal.get());
        }
        DebtNotices.tellBorrowed(server, player, charter, what);
    }

    /**
     * Sells a rescue tug (#1627, ADR 0129): a one-seat pod with no drill, full of fuel, standing in a free place in the
     * bay and registered to the player's charter. It holds no Mole place, so any member may buy one whatever their
     * Mole's state, and as many as they like (#2271), in the places that the bay does not keep for Moles. The record of
     * a tug goes when it docks or is lost ({@link Hangar}).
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
        // Not sold beside "first tug free". A player with a wreck to fetch cannot take the job, so may still buy.
        boolean hasWorkingMole = data.get()
                .slotOf(context.player().getUUID())
                .filter(held -> !held.wrecked())
                .isPresent();
        if (hasWorkingMole && TowJob.takeable(server, charter)) {
            return refuse("job_first");
        }
        boolean free = TowJob.owesTug(server, charter.id());
        ServerLevel level = server.overworld();
        Optional<Hangar.TugPlace> place = Hangar.tugPlace(server, data.get(), anchor.get());
        if (place.isEmpty()) {
            return refuse("bay_full_tug");
        }
        if (!Serials.get(server).isReadable()) {
            return refuse("serials_unreadable");
        }
        // The tug enters the world before the money leaves the account, so a world that refuses it takes nothing.
        Optional<PodEntity> made =
                Pods.spawn(level, PodRegistry.TUG, EntitySpawnReason.TRIGGERED, PodReason.BOUGHT, pod -> {
                    pod.setPos(place.get().at());
                    PodComponents.register(pod, charter.id());
                });
        if (made.isEmpty()) {
            return refuse("pod_failed");
        }
        PodEntity tug = made.get();
        // Only now, so that a refusal above costs nobody their tug; before the charge, so that its price covers it.
        place.get().makesRoom().ifPresent(parked -> Hangar.takeBack(server, data.get(), parked));
        if (!tug.cargo().stow(tug, HoldReason.GEAR, new ItemStack(PodRegistry.TOW_CABLE))) {
            throw new IllegalStateException("a new tug has no free slot for its tow cable");
        }
        if (free) {
            TowJob.useFreeTug(server, charter.id(), tug.getUUID());
        } else {
            buyOnDebt(server, context.player(), charter, HangarPrices.TUG.price(), "tug");
        }
        data.get().holdTug(context.player().getUUID(), tug.getUUID(), free);
        String serial = PodComponents.registration(tug).orElseThrow().serial();
        // action-bar: deepcharter.hangar.tug_bought deepcharter.hangar.tug_free
        context.player()
                .sendOverlayMessage(
                        free
                                ? Component.translatable("deepcharter.hangar.tug_free", serial)
                                : Component.translatable(
                                        "deepcharter.hangar.tug_bought", serial, Money.format(HangarPrices.tug())));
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
        boolean free = offer == HangarView.PaintOffer.FREE;
        Price price = HangarPrices.REPAINT.price();
        if (!free && charter.account() < price.dollars()) {
            return refuseFunds(price.dollars());
        }
        if (!free) {
            Optional<CharterRefusal> refusal = Charters.spend(context.server(), charter.id(), price);
            if (refusal.isPresent()) {
                throw new IllegalStateException("a repaint that passed the funds check was refused: " + refusal.get());
            }
        }
        PodCoat.paint(pod, paint.get());
        context.player()
                .sendOverlayMessage(
                        free
                                ? Component.translatable(
                                        "deepcharter.hangar.painted_free",
                                        serial,
                                        Component.translatable(paint.get().nameKey()))
                                : Component.translatable(
                                        "deepcharter.hangar.painted",
                                        serial,
                                        Component.translatable(paint.get().nameKey()),
                                        Money.format(price.dollars())));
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
                        && !data.isCondemned(pod.getUUID())
                        && !TowJob.holds(context.server(), pod.getUUID())
                        && Hangar.isHome(context.pos(), Vec3.atBottomCenterOf(pod.blockPosition())))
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
        Optional<UUID> holder = data.get().slotHolding(wreck.getUUID()).map(HangarData.Slot::player);
        if (Wrecks.packHasNoRecipient(server, wreck, holder)) {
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
        handBackPack(server, wreck, holder);
        Wrecks.salvage(context.player(), wreck);
        // The salvage took the hold, hopper and rack. What is left goes to the scrapper too: the fuel slot, and what a
        // strongbox kept (its pod had no owner when it went down, #1878).
        for (ItemStack kept : PodStores.takeAll(wreck, HoldReason.SCRAPPED)) {
            if (!context.player().getInventory().add(kept)) {
                context.player().spawnAtLocation(context.player().level(), kept);
            }
        }
        data.get().release(wreck.getUUID());
        Pods.remove(wreck, PodReason.SCRAPPED);
        Records.salvaged(server, charter.id());
        context.player().sendOverlayMessage(Component.translatable("deepcharter.hangar.scrapped"));
        return Optional.empty();
    }

    /**
     * Writes off the player's own wreck, wherever it lies, on the second press: {@link HangarTuning#writeOffCost} goes
     * on the charter's debt (its cash is not touched), the wreck is destroyed with its parts and cargo, and a bare
     * Mole is put in the bay at once, or as soon as the bay has a place ({@link MoleIssue}). Only a recorded wreck can
     * be written off: a working Mole that is merely stuck cannot, so no one writes a pod off to skip the way home. The
     * packs it holds are handed back first. A loaded wreck that holds data this build cannot read is refused (#2118);
     * one that is not loaded is condemned, and kept if it proves unreadable when it loads.
     */
    private static Optional<Component> writeOff(TerminalAction.Context context, boolean confirm) {
        MinecraftServer server = context.server();
        Optional<HangarData> data = HangarData.readable(server);
        if (data.isEmpty()) {
            return refuse("unreadable");
        }
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        ServerPlayer player = context.player();
        Optional<HangarData.Slot> held = data.get().slotOf(player.getUUID());
        if (held.isEmpty()) {
            return refuse("no_mole");
        }
        if (!held.get().wrecked()) {
            return refuse("mole_not_wrecked");
        }
        // A write-off destroys what the wreck holds, so one it cannot read is refused before the arming press, as is
        // one with a pack nobody can be handed.
        Optional<PodEntity> wreck = Hangar.podOf(server, held.get().pod());
        if (wreck.filter(Wrecks::holdsUnreadable).isPresent()) {
            return refuse("wreck_unreadable");
        }
        if (wreck.filter(pod -> Wrecks.packHasNoRecipient(server, pod, Optional.of(player.getUUID())))
                .isPresent()) {
            return refuse("pack_owner_away");
        }
        // Press once to arm, with the terms in full; confirm within the window to write it off. A plain press only ever
        // arms, so a screen whose clock ran out before the server's gives nothing up (#2217).
        long now = server.overworld().getGameTime();
        Armed armed = ARMED.get(player.getUUID());
        if (!confirm
                || armed == null
                || !armed.pod().equals(held.get().pod())
                || now - armed.at() > HangarView.ARM_WINDOW_TICKS) {
            ARMED.put(player.getUUID(), new Armed(held.get().pod(), now));
            // The terms are on the console's screen while it is armed; this line only says it is.
            player.sendOverlayMessage(Component.translatable(
                    "deepcharter.hangar.write_off_armed", HangarView.ARM_WINDOW_TICKS / TICKS_PER_SECOND));
            return Optional.empty();
        }
        // The second click of a double click is not a confirmation.
        if (now - armed.at() < HangarView.CONFIRM_DELAY_TICKS) {
            return Optional.empty();
        }
        ARMED.remove(player.getUUID());
        Price cost = HangarPrices.WRITE_OFF.price();
        // The debt first: a refused one then leaves the wreck as it was.
        Optional<CharterRefusal> refusal = Charters.borrow(server, charter.id(), cost);
        if (refusal.isPresent()) {
            throw new IllegalStateException("a write-off's debt was refused: " + refusal.get());
        }
        Hangar.destroyWreck(server, data.get(), held.get().pod(), player.getUUID());
        data.get().release(held.get().pod());
        data.get().forgetIssue(player.getUUID());
        player.sendOverlayMessage(
                Component.translatable("deepcharter.hangar.written_off", Money.format(cost.dollars())));
        DebtNotices.tellBorrowed(server, player, charter, "write_off");
        SoundPackets.playTo(player, DeepSound.UI_PURCHASE);
        // The bare Mole arrives now; with no place for it, it stays due and the console or the next check brings it.
        MoleIssue.place(server, data.get(), charter, player).ifPresent(why -> {
            if (why.equals("bay_full")) {
                MoleIssue.tellBayFull(player);
            } else {
                player.sendSystemMessage(Component.translatable("deepcharter.hangar.refusal." + why));
            }
        });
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
     * Gives the wreck's pack back to its pilots, or to {@code holder} for a pilot who is away, and tells each player
     * who got stacks.
     */
    static void handBackPack(MinecraftServer server, PodEntity wreck, Optional<UUID> holder) {
        Wrecks.returnPack(server, wreck, holder).forEach((id, count) -> {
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
        Price price = HangarPrices.restore(wreck.chassis()).price();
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
        // A Mole restore sells on debt (#2196): only a bigger chassis can be short of money.
        boolean onDebt = HangarTuning.comesBackOnDebt(wreck.chassis());
        boolean moneyShort = !onDebt && charter.account() < price.dollars();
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
                    Money.format(price.dollars()),
                    catalyst.get().count(),
                    oreName(catalyst.get())));
        }
        if (moneyShort) {
            return refuseFunds(price.dollars());
        }
        if (catalystShort) {
            return refuse(
                    shrine ? "missing_catalyst.badger" : "missing_catalyst.prospector",
                    catalyst.get().count(),
                    oreName(catalyst.get()));
        }
        // A restore ends the wreck: a pack stack goes to its pilot or the holder, so wait for one of them.
        Optional<UUID> holder = data.get().slotHolding(wreck.getUUID()).map(HangarData.Slot::player);
        if (Wrecks.packHasNoRecipient(server, wreck, holder)) {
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
        handBackPack(server, wreck, holder);
        catalyst.ifPresent(taken -> take(player.getInventory(), OreRegistry.item(taken.ore()), taken.count()));
        if (onDebt) {
            buyOnDebt(server, player, charter, price, "restore");
            // A player with nothing must be able to earn again: a Mole leaves the console with a full tank (#2196).
            PodFuel.fillTank(wreck);
        } else {
            Optional<CharterRefusal> refusal = Charters.spend(server, charter.id(), price);
            if (refusal.isPresent()) {
                throw new IllegalStateException("a restore that passed the funds check was refused: " + refusal.get());
            }
        }
        player.sendOverlayMessage(catalyst.map(taken -> Component.translatable(
                        "deepcharter.hangar.restored_with",
                        Money.format(price.dollars()),
                        taken.count(),
                        oreName(taken)))
                .orElseGet(() -> Component.translatable("deepcharter.hangar.restored", Money.format(price.dollars()))));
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
