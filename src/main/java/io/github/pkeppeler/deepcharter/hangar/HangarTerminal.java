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
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodLights;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodStrongbox;
import io.github.pkeppeler.deepcharter.pod.Pods;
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
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import io.github.pkeppeler.deepcharter.wreck.ConvoyWreck;
import io.github.pkeppeler.deepcharter.wreck.CrawlerWreck;
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrail;
import io.github.pkeppeler.deepcharter.wreck.ShrineWreck;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentUtils;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The hangar console: a terminal that needs the town's power, the place to buy a bare Mole when a player has none
 * ({@link #TAKE_MOLE}; the first is free, {@link MoleIssue}), to restore a wreck ({@link #RESTORE_WRECK}) or scrap one
 * ({@link Scrap}), to give up a lost pod ({@link WriteOff}), to move a charter's parts to its bigger pod ({@link
 * #MOVE_PARTS}), and to paint a parked pod ({@link #PAINT_POD}, #1601). Only the paint, the scrap and the
 * write-off take an argument, the paint's id and the pod's, which the server checks; every other action takes none, so
 * the client sends nothing else the server must trust. The console is a pod terminal ({@link PodPick}): the pod it
 * paints is the one its pod switch names.
 *
 * <p>An action does every check, and everything that can throw or refuse, before it takes money or the catalyst: a
 * refusal changes nothing. The catalyst and money go last.
 *
 * <p>A rescue tug, a new Mole and the restore of a Mole or of any pod the charter had are never refused for want of
 * money: what the account cannot cover goes on the charter's debt ({@code Charters.spendOnDebt}, #2196). A write-off
 * goes on the debt whole ({@code Charters.borrow}). Nothing else does.
 */
public final class HangarTerminal {
    public static final Identifier TAKE_MOLE = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "take_mole");
    public static final Identifier RESTORE_WRECK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "restore_wreck");
    /** Asks to scrap the wreck named by {@link #POD_KEY}: the first press, which scraps nothing (#2499). */
    public static final Identifier SCRAP_WRECK = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scrap_wreck");
    /** The second press of a scrap. */
    public static final Identifier CONFIRM_SCRAP = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "confirm_scrap");
    /** Takes back a scrap's first press, sent when its question is left (#2499). */
    public static final Identifier CANCEL_SCRAP = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "cancel_scrap");
    /** Takes back a write-off's first press, sent when its question is left. */
    public static final Identifier CANCEL_WRITE_OFF =
            Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "cancel_write_off");
    /** The pod a press of a scrap or a write-off is for. */
    public static final String POD_KEY = "pod";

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
     * The console's id is not {@code hangar}: the colony stands a terminal on the plinth of the anchor with the type's
     * name, and the hangar anchor is the bay, not a plinth. {@link Hangar} places the console beside the bay.
     */
    public static final TerminalType TYPE =
            TerminalTypes.register(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "hangar_console"));

    /** Blocks within which a crewmate counts as by the console with the player who presses. */
    private static final double CREW_NEAR = 32;

    private HangarTerminal() {}

    static void register() {
        TerminalActions.register(TYPE, TAKE_MOLE, HangarTerminal::takeMole);
        TerminalActions.registerOnPod(TYPE, RESTORE_WRECK, HangarTerminal::restorable, HangarTerminal::restoreWreck);
        TerminalActions.register(TYPE, SCRAP_WRECK, context -> Scrap.press(context, false));
        TerminalActions.register(TYPE, CONFIRM_SCRAP, context -> Scrap.press(context, true));
        TerminalActions.register(TYPE, WRITE_OFF, context -> WriteOff.press(context, false));
        TerminalActions.register(TYPE, CONFIRM_WRITE_OFF, context -> WriteOff.press(context, true));
        TerminalActions.register(TYPE, CANCEL_SCRAP, context -> Scrap.cancel(context.player()));
        TerminalActions.register(TYPE, CANCEL_WRITE_OFF, context -> WriteOff.cancel(context.player()));
        TerminalActions.register(TYPE, MOVE_PARTS, HangarTerminal::moveParts);
        TerminalActions.register(TYPE, BUY_TUG, HangarTerminal::buyTug);
        TerminalActions.registerOnPod(TYPE, PAINT_POD, HangarTerminal::paintPod);
        TerminalActions.register(TYPE, TowJob.TAKE_JOB, TowJob::take);
        PodPick.registerWithBay(TYPE, Hangar::podsAtBay, HangarTerminal::isCharters);
        TerminalWares.register(TYPE, TAKE_MOLE, ware(TAKE_MOLE), "screen.deepcharter.hangar.about.take_mole");
        TerminalWares.register(
                TYPE, RESTORE_WRECK, ware(RESTORE_WRECK), "screen.deepcharter.hangar.about.restore_wreck");
        TerminalWares.register(TYPE, WRITE_OFF, ware(WRITE_OFF), "screen.deepcharter.hangar.about.write_off");
        TerminalWares.register(TYPE, BUY_TUG, ware(BUY_TUG), "screen.deepcharter.hangar.about.buy_tug");
        TerminalWares.register(TYPE, PAINT_POD, ware(PAINT_POD), "screen.deepcharter.hangar.about.paint_pod");
        TerminalFeatures.register(TYPE, HangarView.STREAM_CODEC, HangarTerminal::view);
    }

    /** Whether {@code pod} is one of the charter's own: an unowned pod, the derelict (ADR 0213) among them, is not. */
    private static boolean isCharters(PodEntity pod, Optional<Charter> charter) {
        return charter.filter(own -> isOwn(pod, own)).isPresent();
    }

    /** The ware id of a row that one action sells. */
    public static String ware(Identifier action) {
        return action.getPath();
    }

    /** What the console's screen shows {@code player}. Never throws: unreadable records show nothing. */
    public static HangarView view(
            MinecraftServer server, ServerPlayer player, Optional<Charter> charter, BlockPos pos) {
        Optional<HangarData> data = HangarData.readable(server);
        HangarView.PaintOffer paint = charter.isEmpty()
                ? HangarView.PaintOffer.NO_POD
                : PodPick.served(player, pos, charter)
                        .map(HangarTerminal::paintOffer)
                        .orElse(HangarView.PaintOffer.NO_POD);
        if (data.isEmpty() || charter.isEmpty()) {
            return HangarView.noMole(paint);
        }
        HangarView.Scrapping scrap = Scrap.view(server, player, charter.get(), pos, data.get());
        Optional<LostPods> lost = LostPods.readable(server);
        List<LostPods.Lost> open = lost.map(pods ->
                        WriteOff.open(server, data.get(), pods, charter.get().id(), player.getUUID()))
                .orElse(List.of());
        WriteOff.listed(open);
        return new HangarView(
                moleState(server, data.get(), player.getUUID()),
                lastMole(server, player),
                open.stream()
                        .map(pod -> new HangarView.Lost(
                                pod.pod(),
                                pod.chassis(),
                                pod.serial(),
                                pod.depth(),
                                data.get().slotHolding(pod.pod()).isPresent(),
                                pod.gone(),
                                pod.gone() ? Optional.empty() : WriteOff.lies(server, pod.pod(), pos)))
                        .toList(),
                WriteOff.asked(player.getUUID(), open, server.overworld().getGameTime()),
                restorable(server, player, pos, charter, data.get()).map(pod -> restoreOf(server, charter.get(), pod)),
                paint,
                TowJob.view(server, charter.get()),
                scrap);
    }

    /** The wreck a restore would take: the nearest in reach that {@code charter} may use. */
    private static Optional<PodEntity> restorable(
            MinecraftServer server, ServerPlayer player, BlockPos pos, Optional<Charter> charter, HangarData data) {
        return wrecksInReach(server, player, pos, data).stream()
                .filter(pod -> PodComponents.mayAccess(pod, charter))
                .findFirst();
    }

    /** The wreck the RESTORE button names: none while the records cannot be read, which the press says itself. */
    private static Optional<PodEntity> restorable(TerminalAction.Context context) {
        return HangarData.readable(context.server())
                .flatMap(
                        data -> restorable(context.server(), context.player(), context.pos(), context.charter(), data));
    }

    /** What restoring the wreck {@code pod} would be for {@code charter}: what prices it. */
    static HangarView.Restore restoreOf(MinecraftServer server, Charter charter, PodEntity pod) {
        return new HangarView.Restore(
                pod.getUUID(),
                pod.chassis(),
                PodComponents.registration(pod).map(PodComponents.Registration::serial),
                isOwn(pod, charter),
                WriteOff.depthOf(server, pod));
    }

    /** How deep {@code player}'s last Mole was lost, which prices the next. */
    private static int lastMole(MinecraftServer server, ServerPlayer player) {
        return LostPods.readable(server)
                .map(lost -> lost.lastMole(player.getUUID()))
                .orElse(0);
    }

    /**
     * Whether {@code charter} had {@code pod} before it was a wreck: a pod carries its owner from its first restore or
     * issue on. One that nobody owns, or whose owner is gone, is a find.
     */
    private static boolean isOwn(PodEntity pod, Charter charter) {
        return PodComponents.registration(pod)
                .filter(registration -> registration.owner().equals(charter.id()))
                .isPresent();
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

    private static Optional<Component> refuse(String reason, Object... args) {
        return Optional.of(Component.translatable("deepcharter.hangar.refusal." + reason, args));
    }

    /** The names of {@code tracks}, as the upgrade terminal writes them. */
    private static Component names(List<ComponentTrack> tracks) {
        return ComponentUtils.formatList(
                tracks,
                Component.literal(", "),
                track -> Component.translatable("deepcharter.upgrade.track." + track.id()));
    }

    /** The refusal of an account short of {@code dollars}, the key named whole so the money gate reads its figure. */
    private static Optional<Component> refuseFunds(long dollars) {
        return Optional.of(
                Component.translatable("deepcharter.hangar.refusal.insufficient_funds", Money.format(dollars)));
    }

    /**
     * Puts a bare Mole in the bay for the presser, who must hold no place: free when they are due one ({@link
     * HangarData#isDue}, so a full bay is no loss), else for what restoring the last one would have cost, on debt
     * for what the account cannot cover.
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
        // Asked before the new one is on record, which forgets the last.
        int lastMole = lastMole(server, player);
        Optional<String> refused = MoleIssue.place(server, data.get(), charter, player);
        if (refused.isPresent()) {
            String reason = refused.get();
            return refuse(
                    reason.equals("bay_full")
                            ? Hangar.bayFullKey(
                                    reason,
                                    server.overworld(),
                                    Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow(),
                                    Chassis.MOLE)
                            : reason);
        }
        // Only a Mole that cost money sounds bought (#2217).
        if (free) {
            SoundPackets.playTo(player, DeepSound.UI_CONFIRM);
        } else {
            buyOnDebt(server, player, charter, HangarPrices.NEW_MOLE.price(lastMole), "mole");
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
            return refuse(Hangar.bayFullKey("bay_full_tug", level, anchor.get(), Chassis.TUG));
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
        Terminals.say(
                context.player(),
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
        Optional<PodEntity> served = context.pod();
        if (served.isEmpty()) {
            return refuse("paint_no_pod");
        }
        PodEntity pod = served.get();
        HangarView.PaintOffer offer = paintOffer(pod);
        switch (offer) {
            case NO_POD -> throw new IllegalStateException("a served pod is never offered as no pod");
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
     * What a pick would do to {@code pod}, one of the charter's own as the console serves no other: only a working pod
     * takes paint. Never throws.
     */
    private static HangarView.PaintOffer paintOffer(PodEntity pod) {
        if (Wrecks.isWreck(pod)) {
            return HangarView.PaintOffer.WRECK;
        }
        if (Versioned.readable(pod, PodCoat.COAT).isEmpty()) {
            return HangarView.PaintOffer.UNREADABLE;
        }
        return PodCoat.firstPickFree(pod) ? HangarView.PaintOffer.FREE : HangarView.PaintOffer.REPAINT;
    }

    /**
     * Every wreck in reach of the console, the nearest first, except the founding Mole before it is repaired. Restore
     * takes the first one the charter may use; a scrap picks among them ({@link Scrap}).
     */
    static List<PodEntity> wrecksInReach(MinecraftServer server, ServerPlayer player, BlockPos pos, HangarData data) {
        Vec3 console = Vec3.atCenterOf(pos);
        // entity-query: wreckRadius round the console the player stands within reach of is within 30 blocks of the
        // player, which tick at the lowest simulation distance (EntityQueryAuditTest measures it); a miss refuses
        // before anything is spent
        return player
                .level()
                .getEntitiesOfClass(PodEntity.class, new AABB(pos).inflate(HangarTuning.DEFAULT.wreckRadius()))
                .stream()
                .filter(pod -> Wrecks.isWreck(pod)
                        && !Hangar.isUnrepairedDerelict(data, pod.getUUID())
                        && !data.isCondemned(pod.getUUID())
                        && !TowJob.holds(server, pod.getUUID())
                        && Hangar.isHome(pos, Vec3.atBottomCenterOf(pod.blockPosition())))
                .sorted(Comparator.comparingDouble(pod -> pod.position().distanceToSqr(console)))
                .toList();
    }

    /** The reason, as a refusal, that none of {@code inReach} is the charter's to use; empty when one is. */
    static Optional<Component> unusable(List<PodEntity> inReach, Optional<Charter> charter) {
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
     * Moves the charter's parts to its bigger pod (#1681, SPEC section 7: parts move over when you change chassis).
     * Exactly two of the charter's working pods must stand at the bay or before its door ({@link Hangar#podsAtBay}),
     * with nobody aboard, on chassis of different caps: the parts go from the smaller to the bigger. The player names
     * no pod, so the client sends nothing the server must trust. Each track's better part ends on the bigger pod and
     * the one it displaces goes back to the smaller ({@link PodComponents#moveBetterParts}): nothing drops and nothing
     * costs money.
     */
    private static Optional<Component> moveParts(TerminalAction.Context context) {
        Charter charter = context.charter()
                .orElseThrow(() -> new IllegalStateException("the hangar console is for charters only"));
        List<PodEntity> owned = Hangar.podsAtBay(context.player().level(), context.pos()).stream()
                // A pod whose components cannot be read shows no registration, so it never counts. A tug takes
                // a tank only and is used up at the dock, so it is no pod to move parts to or from.
                .filter(pod -> !pod.chassis().isTug() && isOwn(pod, charter))
                .toList();
        List<PodEntity> parked = owned.stream()
                .filter(pod -> !Wrecks.isWreck(pod) && !pod.isVehicle())
                .toList();
        if (parked.size() > 2) {
            return refuse("move_too_many", parked.size());
        }
        if (parked.size() < 2) {
            // Say why a pod of the charter in reach did not count, so the player knows what to fix.
            MutableComponent refusal =
                    Component.translatable("deepcharter.hangar.refusal.move_needs_two", parked.size());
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
        if (first.chassis().rank() == second.chassis().rank()) {
            return refuse("move_same_cap");
        }
        boolean upward = first.chassis().rank() < second.chassis().rank();
        PodEntity from = upward ? first : second;
        PodEntity to = upward ? second : first;
        String fromSerial = PodComponents.registration(from).orElseThrow().serial();
        String toSerial = PodComponents.registration(to).orElseThrow().serial();
        List<PodComponents.Moved> moved = PodComponents.moveBetterParts(from, to, charter.id());
        if (moved.isEmpty()) {
            return refuse("move_nothing", toSerial, fromSerial);
        }
        // A part held to a cap counts on either pod: one that came back can be over the smaller cap too.
        List<ComponentTrack> back = new ArrayList<>();
        List<ComponentTrack> cappedTo = new ArrayList<>();
        List<ComponentTrack> cappedFrom = new ArrayList<>();
        for (PodComponents.Moved move : moved) {
            if (heldToCap(move.track(), move.part(), to, charter)) {
                cappedTo.add(move.track());
            }
            if (move.displaced().isPresent()) {
                back.add(move.track());
            }
            if (move.displaced()
                    .filter(own -> heldToCap(move.track(), own, from, charter))
                    .isPresent()) {
                cappedFrom.add(move.track());
            }
        }
        long capped = (long) cappedTo.size() + cappedFrom.size();
        MutableComponent bar = Component.translatable("deepcharter.hangar.moved", parts(moved.size()), toSerial);
        // The page has room for which pod, and where they are few enough, for the parts' names.
        MutableComponent named = Component.translatable(
                "screen.deepcharter.hangar.moved",
                toSerial,
                names(moved.stream().map(PodComponents.Moved::track).toList()));
        MutableComponent counted =
                Component.translatable("screen.deepcharter.hangar.moved.short", parts(moved.size()), toSerial);
        if (!back.isEmpty()) {
            bar.append(Component.translatable("deepcharter.hangar.moved.back", (long) back.size()));
            named.append(Component.translatable("screen.deepcharter.hangar.moved.back", fromSerial, names(back)));
            counted.append(
                    Component.translatable("screen.deepcharter.hangar.moved.back.short", back.size(), fromSerial));
        }
        if (capped > 0) {
            bar.append(Component.translatable("deepcharter.hangar.moved.capped", capped));
        }
        if (!cappedTo.isEmpty()) {
            named.append(Component.translatable("screen.deepcharter.hangar.moved.capped", toSerial, names(cappedTo)));
        }
        if (!cappedFrom.isEmpty()) {
            named.append(
                    Component.translatable("screen.deepcharter.hangar.moved.capped", fromSerial, names(cappedFrom)));
        }
        if (!cappedTo.isEmpty() && !cappedFrom.isEmpty()) {
            counted.append(Component.translatable("screen.deepcharter.hangar.moved.capped.both", capped));
        } else if (capped > 0) {
            counted.append(Component.translatable(
                    "screen.deepcharter.hangar.moved.capped.short",
                    capped,
                    cappedTo.isEmpty() ? fromSerial : toSerial));
        }
        Terminals.say(context.player(), named, counted, bar);
        SoundPackets.playTo(context.player(), DeepSound.UI_CONFIRM);
        // The bay moved off a pod with a full hold: nothing is lost, but the hold takes nothing until it fits.
        if (from.cargo().isReadable() && from.cargo().isOver(from)) {
            context.player()
                    .sendSystemMessage(Component.translatable(
                            "deepcharter.hangar.moved.hold_over",
                            fromSerial,
                            PodCargo.overLine(
                                    from.cargo().occupied(), PodStats.of(from).cargoSlots())));
        }
        // The same for a rack moved off a pod with more brick than its stock rack takes (#2311).
        int rackSize = PodLining.rackSize(from);
        PodLining.readable(from)
                .map(PodLining.State::bricks)
                .filter(bricks -> PodCargo.isOver(bricks, rackSize))
                .ifPresent(bricks -> context.player()
                        .sendSystemMessage(Component.translatable(
                                "deepcharter.hangar.moved.rack_over",
                                fromSerial,
                                PodLining.rackOverLine(bricks, rackSize))));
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

    /**
     * True when {@code part} of {@code track}, now on {@code pod}, works held to its cap; another charter's part does
     * not work.
     */
    private static boolean heldToCap(ComponentTrack track, PartLabel part, PodEntity pod, Charter charter) {
        return part.tier() > pod.chassis().cap(track) && part.charter().equals(charter.id());
    }

    /**
     * Gives the wreck's pack back to its pilots, or to {@code holder} for a pilot who is away, and tells each player
     * who got stacks whose they are and from which wreck. {@code payer} is told of a pilot's own pack that went home,
     * at their next login when they are away.
     */
    static void handBackPack(MinecraftServer server, PodEntity wreck, Optional<UUID> holder, Optional<UUID> payer) {
        Optional<String> serial = PodComponents.registration(wreck).map(PodComponents.Registration::serial);
        Wrecks.returnPack(server, wreck, holder).forEach(returned -> {
            ServerPlayer recipient = server.getPlayerList().getPlayer(returned.recipient());
            boolean home = returned.recipient().equals(returned.pilot());
            String pilot = Hangar.nameOf(server, returned.pilot());
            if (recipient != null) {
                recipient.sendSystemMessage(
                        home
                                ? Component.translatable(
                                        "deepcharter.hangar.pack_returned", wreckName(serial), returned.stacks())
                                : Component.translatable(
                                        "deepcharter.hangar.pack_held", pilot, wreckName(serial), returned.stacks()));
            }
            payer.filter(id -> home && !id.equals(returned.pilot())).ifPresent(id -> {
                ServerPlayer paid = server.getPlayerList().getPlayer(id);
                if (paid != null) {
                    paid.sendSystemMessage(wentHome(pilot, serial));
                } else {
                    HangarData.readable(server)
                            .ifPresent(data -> data.owePackNotice(new HangarData.PackNotice(id, pilot, serial)));
                }
            });
        });
    }

    /** The line for whoever paid for a wreck, once a pilot's pack has gone home from it. */
    static Component wentHome(String pilot, Optional<String> serial) {
        return Component.translatable("deepcharter.hangar.pack_went_home", pilot, wreckName(serial));
    }

    private static Component wreckName(Optional<String> serial) {
        return serial.<Component>map(Component::literal)
                .orElseGet(() -> Component.translatable("deepcharter.hangar.pack_wreck_unnamed"));
    }

    /**
     * Restores the nearest wreck in reach of the console that the charter may access. A pod the charter had is priced
     * by the depth it was lost at, on debt for what the account cannot cover, and needs no ore (#2419). A wreck it
     * finds costs its kind's price and catalyst.
     */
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
        List<PodEntity> inReach = wrecksInReach(server, player, context.pos(), data.get());
        Optional<Component> unusable = unusable(inReach, Optional.of(charter));
        if (unusable.isPresent()) {
            return unusable;
        }
        PodEntity wreck = context.pod().orElseThrow();
        HangarTuning.RestoreCost cost = tuning.restoreCost(wreck.chassis());
        boolean own = isOwn(wreck, charter);
        Price price = own
                ? HangarPrices.RESTORE.price(WriteOff.depthOf(server, wreck))
                : HangarPrices.restore(wreck.chassis()).price();
        // A wreck nobody owns is registered to the charter that restores it. The lore wreck keeps its own serial; any
        // other takes one.
        boolean unowned = PodComponents.registration(wreck).isEmpty();
        Optional<String> lore = PodComponents.loreSerial(wreck);
        if (unowned && !Serials.get(server).isReadable()) {
            return refuse("serials_unreadable");
        }
        if (unowned && lore.filter(Serials.get(server)::isHeld).isPresent()) {
            return refuse("serial_held", lore.get());
        }
        // The next crew's: the head, the shrine and Checkpoint give each charter one (ADR 0279).
        if (unowned && wreck.chassis().equals(Chassis.HAULER) && ConvoyWreck.hasHadItsHauler(server, charter.id())) {
            return refuse("hauler_had");
        }
        if (unowned && wreck.chassis().equals(Chassis.BADGER) && ShrineWreck.hasHadItsBadger(server, charter.id())) {
            return refuse("badger_had");
        }
        // Too dear to give a crew two of while nobody can tell.
        if (unowned && wreck.chassis().equals(Chassis.CRAWLER)) {
            if (!CrawlerWreck.isReadable(server)) {
                return refuse("crawler_unreadable");
            }
            if (CrawlerWreck.hasHadItsCrawler(server, charter.id())) {
                return refuse("crawler_had");
            }
        }
        // Only a chassis that takes something rare can be short of it: a Mole restore takes money alone (#1609).
        // Short of both, the refusal names both, so a player does not learn the second only after fixing the first.
        Optional<HangarTuning.Rare> rare = own ? Optional.empty() : cost.rare();
        // Only the first restore of a bigger chassis is a purchase that can be short of money.
        boolean onDebt = own || wreck.chassis().equals(Chassis.MOLE);
        boolean moneyShort = !onDebt && charter.account() < price.dollars();
        boolean rareShort = rare.isPresent()
                && count(player.getInventory(), rare.get().item()) < rare.get().count();
        // Each chassis says where its own comes from: the Prospector's bay's locker, the Basin's node (#2550), the
        // Great Listener's (#713), and for the Badger its shrine until a charter has had one, layer 3's rock after
        // that (#2551).
        boolean hauler = wreck.chassis().equals(Chassis.HAULER);
        boolean crawler = wreck.chassis().equals(Chassis.CRAWLER);
        boolean badger = wreck.chassis().equals(Chassis.BADGER);
        boolean shrine = badger && ShrineWreck.isOfferingLeft(server);
        if (moneyShort && rareShort) {
            return Optional.of(Component.translatable(
                    hauler
                            ? "deepcharter.hangar.refusal.missing_money_and_catalyst.hauler"
                            : crawler
                                    ? "deepcharter.hangar.refusal.missing_money_and_catalyst.crawler"
                                    : shrine
                                            ? "deepcharter.hangar.refusal.missing_money_and_catalyst.badger_shrine"
                                            : badger
                                                    ? "deepcharter.hangar.refusal.missing_money_and_catalyst.badger"
                                                    : "deepcharter.hangar.refusal.missing_money_and_catalyst.prospector",
                    Money.format(price.dollars()),
                    rare.get().count(),
                    rare.get().title()));
        }
        if (moneyShort) {
            return refuseFunds(price.dollars());
        }
        if (rareShort) {
            Optional<ServerPlayer> holder = crewmateWith(player, charter, rare.get());
            if (holder.isPresent()) {
                return refuse(
                        "catalyst_with_crewmate",
                        holder.get().getScoreboardName(),
                        rare.get().title());
            }
            return refuse(
                    hauler
                            ? "missing_catalyst.hauler"
                            : crawler
                                    ? "missing_catalyst.crawler"
                                    : shrine
                                            ? "missing_catalyst.badger_shrine"
                                            : badger ? "missing_catalyst.badger" : "missing_catalyst.prospector",
                    rare.get().count(),
                    rare.get().title());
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
        // Whoever left the switch of a wreck that was not this charter's, it starts lit (#2820).
        if (unowned || (!own && holder.isEmpty())) {
            PodLights.lightAgain(wreck);
        }
        if (unowned) {
            if (lore.isPresent()) {
                PodComponents.registerLoreWreck(wreck, charter.id());
            } else {
                PodComponents.register(wreck, charter.id());
                // The name a wreck was given is the wreck's: the registration names the pod now.
                wreck.setCustomName(null);
            }
        } else if (!own && holder.isEmpty()) {
            // Its charter is gone: from now on it is this one's.
            PodComponents.transfer(wreck, charter.id());
            ProspectorTrail.own(server, charter.id(), wreck);
            data.get().moveHeld(charter.id(), wreck.getUUID());
        }
        handBackPack(server, wreck, holder, Optional.of(player.getUUID()));
        rare.ifPresent(taken -> take(player.getInventory(), taken.item(), taken.count()));
        if (onDebt) {
            buyOnDebt(server, player, charter, price, "restore");
            // A player with nothing must be able to earn again: what comes back on debt has a full tank (#2196).
            PodFuel.fillTank(wreck);
        } else {
            Optional<CharterRefusal> refusal = Charters.spend(server, charter.id(), price);
            if (refusal.isPresent()) {
                throw new IllegalStateException("a restore that passed the funds check was refused: " + refusal.get());
            }
        }
        String serial = PodComponents.registration(wreck).orElseThrow().serial();
        Terminals.say(
                player,
                rare.map(taken -> Component.translatable(
                                "deepcharter.hangar.restored_with",
                                serial,
                                Money.format(price.dollars()),
                                taken.count(),
                                taken.title()))
                        .orElseGet(() -> Component.translatable(
                                "deepcharter.hangar.restored", serial, Money.format(price.dollars()))));
        cost.transmission().ifPresent(transmission -> Transmissions.fire(server, charter.id(), transmission));
        HangarEvents.LOSS_PAID
                .invoker()
                .onLossPaid(server, wreck.getUUID(), HangarEvents.WayBack.RESTORED, price.dollars());
        HangarEvents.RESTORED.invoker().onRestored(server, player, wreck);
        return Optional.empty();
    }

    /** A crewmate near {@code player} who carries what a restore takes: the one who presses must have it. */
    private static Optional<ServerPlayer> crewmateWith(ServerPlayer player, Charter charter, HangarTuning.Rare rare) {
        return player.level().players().stream()
                .filter(other -> other != player
                        && other.distanceTo(player) <= CREW_NEAR
                        && charter.onRoster(other.getUUID())
                        && count(other.getInventory(), rare.item()) >= rare.count())
                .findFirst();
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
