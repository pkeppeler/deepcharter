package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.playlog.PlayLog;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The server-side API of terminals, and the one place a player's request reaches one. Every request is checked first,
 * in this order: the player is within reach ({@link #inReach}), the block is a terminal, the charter data and (for a
 * terminal that needs power) the power data are readable, the player is on a charter (for a charter-only terminal), and
 * the town has power. Unreadable saved data is refused as {@code STATE_UNREADABLE}, never thrown. A refused request
 * changes nothing, and the player is told why.
 * Call everything on the server thread.
 */
public final class Terminals {
    /** Places where a terminal needs the town's power though its type does not. */
    private static final Map<TerminalType, BiPredicate<MinecraftServer, BlockPos>> DARK_PLACES = new HashMap<>();

    /** What the handler running for a player says it did, until {@link #act} puts it in the answer. */
    private static final Map<ServerPlayer, TerminalView.Said> SAID = new WeakHashMap<>();

    private Terminals() {}

    /**
     * The terminals of {@code type} at the positions {@code where} answers true for are dead until the town has power,
     * whatever the type says. {@code where} is asked of both halves of a terminal. Once per type, while mods
     * initialise.
     */
    public static void darkUntilPowered(TerminalType type, BiPredicate<MinecraftServer, BlockPos> where) {
        if (DARK_PLACES.putIfAbsent(type, where) != null) {
            throw new IllegalArgumentException(type.id().toString());
        }
    }

    /**
     * Says what the press {@code player} made did, from its action's handler (#2534): the answer's page shows it, and a
     * page that was closed meanwhile puts it on the action bar.
     */
    public static void say(ServerPlayer player, Component line) {
        say(player, line, line, line);
    }

    /** As {@link #say(ServerPlayer, Component)}, where the page has room for more ({@link TerminalView.Said}). */
    public static void say(ServerPlayer player, Component page, Component shortPage, Component bar) {
        SAID.put(player, new TerminalView.Said(page, shortPage, bar));
    }

    /**
     * The line for a purchase that went to {@code player}'s pack (#2587): what {@code item} is and how many they now
     * carry. Ask once it is in the pack, and {@link #say} it.
     */
    public static Component packed(ServerPlayer player, Item item) {
        return Component.translatable(
                "message.deepcharter.terminal.packed",
                new ItemStack(item).getHoverName(),
                player.getInventory().countItem(item));
    }

    /** Whether the terminal of {@code type} at {@code pos} needs the town's power. Safe on a tick path. */
    static boolean needsPower(MinecraftServer server, TerminalType type, BlockPos pos) {
        BiPredicate<MinecraftServer, BlockPos> dark = DARK_PLACES.get(type);
        return type.needsPower() || (dark != null && dark.test(server, pos));
    }

    /**
     * Opens the terminal at {@code pos} for {@code player}: a working terminal sends the client its {@link
     * TerminalView}, a dead one is refused. The upper half of a terminal opens its lower half.
     */
    // test-seam: the refusal is the typed outcome; refuse() tells the player a tick later
    public static Optional<TerminalRefusal> open(ServerPlayer player, BlockPos clicked) {
        BlockPos pos = TerminalBlock.lowerHalf(player.level(), clicked);
        return switch (access(player, pos)) {
            case Access.Denied denied -> refuse(player, denied.refusal());
            case Access.Granted granted -> {
                Optional<TerminalRefusal> down = down(player.level().getServer(), granted.type(), pos);
                if (down.isPresent()) {
                    yield refuse(player, granted.type(), down.get());
                }
                sendView(player, pos, granted, UnaryOperator.identity());
                TerminalEvents.OPENED.invoker().onOpened(player.level().getServer(), granted.type(), player, pos);
                yield Optional.empty();
            }
        };
    }

    /**
     * Runs {@code action} at the terminal at {@code pos} for {@code player}: it needs a terminal that runs ({@link
     * #canServe}) and a handler from {@link TerminalActions#register}. A refusal is told on the page it was made on,
     * which covers the action bar; one that leaves the page nothing to show closes it.
     */
    // test-seam: a press on a page drawn this tick, which so shows the pod the action would act on
    public static Optional<TerminalRefusal> act(
            ServerPlayer player, BlockPos pos, Identifier action, CompoundTag args) {
        return act(player, pos, target -> true, action, args);
    }

    /** As {@link #act}, for a press on a page that showed the pod {@code shown}, or no pod. */
    // test-seam: as open
    public static Optional<TerminalRefusal> press(
            ServerPlayer player, BlockPos pos, Optional<UUID> shown, Identifier action, CompoundTag args) {
        return act(player, pos, target -> shown.equals(Optional.of(target.getUUID())), action, args);
    }

    /** {@code showed} is true of the pod the press's page showed. */
    private static Optional<TerminalRefusal> act(
            ServerPlayer player, BlockPos pos, Predicate<PodEntity> showed, Identifier action, CompoundTag args) {
        return switch (access(player, pos)) {
            case Access.Denied denied -> {
                if (ServerPlayNetworking.canSend(player, TerminalClosedPayload.TYPE)) {
                    ServerPlayNetworking.send(player, new TerminalClosedPayload(pos.immutable()));
                }
                yield refuse(player, denied.refusal());
            }
            case Access.Granted granted -> {
                SAID.remove(player);
                Optional<Refused> refused;
                try {
                    refused = run(player, granted, pos, showed, action, args);
                } catch (RuntimeException failed) {
                    SAID.remove(player);
                    // A page holds a button until its press is answered, so a press that failed is answered too.
                    try {
                        sendView(player, pos, granted, view -> view.answering(Optional.empty()));
                    } catch (RuntimeException unsent) {
                        failed.addSuppressed(unsent);
                    }
                    throw failed;
                }
                Optional<TerminalView.Said> said = Optional.ofNullable(SAID.remove(player));
                if (refused.isPresent()) {
                    Component line = refused.get().line();
                    sendView(player, pos, granted, view -> view.refusing(line));
                    yield refuse(player, granted.type(), refused.get().reason());
                }
                // A client that takes no view has no page to say it on.
                said.filter(lines -> !ServerPlayNetworking.canSend(player, TerminalViewPayload.TYPE))
                        // action-bar: deepcharter.hangar.moved deepcharter.hangar.moved.back
                        // action-bar: deepcharter.hangar.moved.capped deepcharter.hangar.tug_bought
                        // action-bar: deepcharter.hangar.tug_free deepcharter.hangar.restored
                        // action-bar: deepcharter.hangar.restored_with deepcharter.market.pressed
                        // action-bar: message.deepcharter.terminal.packed message.deepcharter.fuel.reserve_bought
                        // action-bar: message.deepcharter.fuel.can_filled message.deepcharter.fuel.can_filled_short
                        .ifPresent(lines -> player.sendOverlayMessage(lines.bar()));
                sendView(player, pos, granted, view -> view.answering(said));
                TerminalEvents.ACTED.invoker().onActed(player.level().getServer(), granted.type(), player, action);
                yield Optional.empty();
            }
        };
    }

    /**
     * Whether a terminal of {@code type} runs now: its saved data is readable, it has the power it needs and the
     * building it stands in is awake. When false it refuses every request, so a gate that holds a pod or player until
     * it acts holds only while this is true. Safe
     * on a tick path.
     */
    public static boolean canServe(MinecraftServer server, TerminalType type) {
        return dataReadable(server, type, type.needsPower())
                && down(server, type, type.needsPower()).isEmpty();
    }

    /** {@link #canServe(MinecraftServer, TerminalType)} for the terminal that stands at {@code pos}. */
    public static boolean canServe(MinecraftServer server, TerminalType type, BlockPos pos) {
        boolean needsPower = needsPower(server, type, pos);
        return dataReadable(server, type, needsPower)
                && down(server, type, needsPower).isEmpty();
    }

    /** Why the terminal at {@code pos}, whose data is readable, does not run: no power, or a shut building. */
    private static Optional<TerminalRefusal> down(MinecraftServer server, TerminalType type, BlockPos pos) {
        boolean needsPower = needsPower(server, type, pos);
        if (!dataReadable(server, type, needsPower)) {
            return Optional.of(TerminalRefusal.NO_POWER);
        }
        return down(server, type, needsPower);
    }

    private static Optional<TerminalRefusal> down(MinecraftServer server, TerminalType type, boolean needsPower) {
        if (needsPower && !TownPower.get(server).powered()) {
            return Optional.of(TerminalRefusal.NO_POWER);
        }
        return Buildings.serves(server, type) ? Optional.empty() : Optional.of(TerminalRefusal.BUILDING_SHUT);
    }

    /**
     * Turns the town's power on, for every charter, as {@code player} putting the fuse in. False, changing nothing,
     * when it is on already or the saved power is unreadable.
     */
    public static boolean powerOn(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        TownPower power = TownPower.get(server);
        if (!power.isReadable() || !power.switchOn(server.overworld().getGameTime())) {
            return false;
        }
        TerminalEvents.POWERED.invoker().onPowered(server, player);
        return true;
    }

    /**
     * Whether the saved data a request at a {@code type} terminal reads is readable: the charters, and the power for a
     * terminal that needs it.
     */
    private static boolean dataReadable(MinecraftServer server, TerminalType type, boolean needsPower) {
        return Charters.isReadable(server)
                && (!needsPower || TownPower.get(server).isReadable())
                && Buildings.readableFor(server, type);
    }

    /**
     * The pods parked at the terminal at {@code pos}, nearest first: within {@link TerminalTuning#parkedRadius()}
     * blocks of its
     * middle, and neither flying nor drilling. Safe on both sides, but it knows no owners: the server serves from
     * {@link #parkedPods(ServerLevel, BlockPos, Optional)}, and a pod terminal serves and shows the pod {@link PodPick}
     * picks from it.
     */
    public static List<PodEntity> parkedPods(Level level, BlockPos pos) {
        double radius = TerminalTuning.DEFAULT.parkedRadius();
        // entity-query: 8 blocks round a terminal the player stands within reach of (and the client's own world), so
        // the chunks are entity-ticking
        return nearestFirst(
                pos,
                level.getEntitiesOfClass(PodEntity.class, new AABB(pos).inflate(radius), pod -> isParkedAt(pod, pos)));
    }

    private static List<PodEntity> nearestFirst(BlockPos pos, List<PodEntity> pods) {
        Vec3 centre = Vec3.atCenterOf(pos);
        return pods.stream()
                .sorted(Comparator.comparingDouble(pod -> pod.position().distanceToSqr(centre)))
                .toList();
    }

    /**
     * Whether {@code pod} is parked at the terminal at {@code pos}: within {@link TerminalTuning#parkedRadius()}
     * blocks of its middle, and neither flying nor drilling.
     */
    public static boolean isParkedAt(PodEntity pod, BlockPos pos) {
        double radius = TerminalTuning.DEFAULT.parkedRadius();
        return isStill(pod) && pod.position().distanceToSqr(Vec3.atCenterOf(pos)) <= radius * radius;
    }

    private static boolean isStill(PodEntity pod) {
        return !pod.flying() && !pod.drilling();
    }

    /**
     * Whether {@code player} is within reach of the terminal at {@code pos}: the distance a request is served from. A
     * player on foot reaches from their eyes. A player seated in a pod, in any seat (#1447), reaches from the pod's
     * box, and only while the pod stands within {@link TerminalTuning#parkedRadius()} of the terminal, as a parked pod
     * does: a wide pod's corner alone does not reach a terminal that would not serve it.
     */
    public static boolean inReach(ServerPlayer player, BlockPos pos) {
        double range = TerminalTuning.DEFAULT.maxDistance();
        double parked = TerminalTuning.DEFAULT.parkedRadius();
        Vec3 centre = Vec3.atCenterOf(pos);
        return SeatedTerminals.seat(player)
                .map(pod -> pod.getBoundingBox().distanceToSqr(centre) <= range * range
                        && pod.position().distanceToSqr(centre) <= parked * parked)
                .orElseGet(() -> player.getEyePosition().distanceToSqr(centre) <= range * range);
    }

    /**
     * The pods of {@link #parkedPods(Level, BlockPos)} that {@code charter}, the acting player's if on one, may use
     * ({@link PodComponents#mayAccess}). The charter's own pods come first, then unowned ones, each nearest first: a
     * stranger's
     * unowned pod parked nearer never hides the player's own.
     */
    public static List<PodEntity> parkedPods(ServerLevel level, BlockPos pos, Optional<Charter> charter) {
        return usable(parkedPods(level, pos), charter);
    }

    /**
     * As {@link #parkedPods(ServerLevel, BlockPos, Optional)}, of the pods in {@code standing} in place of those round
     * the terminal.
     */
    static List<PodEntity> parkedAmong(List<PodEntity> standing, BlockPos pos, Optional<Charter> charter) {
        return usable(
                nearestFirst(pos, standing.stream().filter(Terminals::isStill).toList()), charter);
    }

    /** The pods of {@code parked} that {@code charter} may use, its own first. */
    private static List<PodEntity> usable(List<PodEntity> parked, Optional<Charter> charter) {
        return parked.stream()
                .filter(pod -> PodComponents.mayAccess(pod, charter))
                .sorted(Comparator.comparing(
                        pod -> PodComponents.ownerCharter(pod).isEmpty()))
                .toList();
    }

    private sealed interface Access {
        record Granted(TerminalType type, Optional<Charter> charter) implements Access {}

        record Denied(TerminalRefusal refusal) implements Access {}
    }

    private static Access access(ServerPlayer player, BlockPos pos) {
        if (!inReach(player, pos)) {
            return new Access.Denied(TerminalRefusal.TOO_FAR);
        }
        if (!(player.level().getBlockEntity(pos) instanceof TerminalBlockEntity terminal)) {
            return new Access.Denied(TerminalRefusal.NO_SUCH_TERMINAL);
        }
        TerminalType type = terminal.type();
        MinecraftServer server = player.level().getServer();
        // Gameplay code never throws on unreadable saved data: it refuses, and the data stays as it was.
        if (!dataReadable(server, type, needsPower(server, type, pos))) {
            return new Access.Denied(TerminalRefusal.STATE_UNREADABLE);
        }
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        if (type.access() == TerminalType.Access.CHARTER_ONLY && charter.isEmpty()) {
            return new Access.Denied(TerminalRefusal.NOT_ON_A_CHARTER);
        }
        return new Access.Granted(type, charter);
    }

    /** A press that was refused: the typed reason, and the line the page shows. */
    private record Refused(TerminalRefusal reason, Component line) {
        /** A refusal by the terminal itself, not by the action. */
        static Refused of(TerminalType type, TerminalRefusal reason) {
            return new Refused(reason, Terminals.line(type, reason));
        }
    }

    private static Optional<Refused> run(
            ServerPlayer player,
            Access.Granted access,
            BlockPos pos,
            Predicate<PodEntity> showed,
            Identifier action,
            CompoundTag args) {
        MinecraftServer server = player.level().getServer();
        Optional<TerminalRefusal> down = down(server, access.type(), pos);
        if (down.isPresent()) {
            return Optional.of(Refused.of(access.type(), down.get()));
        }
        Optional<TerminalActions.Registered> registered = TerminalActions.find(access.type(), action);
        if (registered.isEmpty()) {
            return Optional.of(Refused.of(access.type(), TerminalRefusal.NO_SUCH_ACTION));
        }
        TerminalAction handler = registered.get().handler();
        TerminalAction.Context unaimed =
                new TerminalAction.Context(server, player, access.charter(), access.type(), pos.immutable(), args);
        Optional<Component> refusal;
        if (registered.get().target().isPresent()) {
            Optional<PodEntity> pod = registered.get().target().get().apply(unaimed);
            // With no pod to act on, the action words its own refusal: another crew's pod parked here is no change.
            if (pod.isPresent() && !showed.test(pod.get())) {
                return Optional.of(Refused.of(access.type(), TerminalRefusal.POD_CHANGED));
            }
            TerminalAction.Context aimed = unaimed.on(pod);
            refusal = PlayLog.acting(player, () -> handler.run(aimed));
        } else {
            refusal = PodPick.withoutPod(action, () -> PlayLog.acting(player, () -> handler.run(unaimed)));
        }
        if (refusal.isPresent()) {
            // action-bar: deepcharter.charter.refusal.* deepcharter.hangar.refusal.* deepcharter.upgrade.refusal.*
            // action-bar: deepcharter.market.refusal.* message.deepcharter.outpost.unreadable
            // action-bar: message.deepcharter.outpost.not_yours message.deepcharter.outpost.closed
            // action-bar: message.deepcharter.outpost.closed_dormant
            // action-bar: message.deepcharter.repair.bad_amount message.deepcharter.repair.no_pod
            // action-bar: message.deepcharter.repair.wreck message.deepcharter.repair.hull_full
            // action-bar: message.deepcharter.repair.engine_clean message.deepcharter.repair.engine_unreadable
            // action-bar: message.deepcharter.repair.service_cannot_pay message.deepcharter.repair.scrape_not_limp
            // action-bar: message.deepcharter.repair.scrape_running message.deepcharter.repair.unknown_item
            // action-bar: message.deepcharter.repair.no_room message.deepcharter.suit.unknown_track
            // action-bar: message.deepcharter.fuse.unknown message.deepcharter.fuse.unreadable
            // action-bar: message.deepcharter.fuse.awake message.deepcharter.fuse.carried
            // action-bar: message.deepcharter.fuse.no_room message.deepcharter.fuse.not_yet.*
            // action-bar: message.deepcharter.suit.tracks_unreadable message.deepcharter.suit.already_fitted
            // action-bar: message.deepcharter.suit.top_tier message.deepcharter.suit.not_next
            // action-bar: message.deepcharter.fuel.bad_amount message.deepcharter.fuel.no_pod
            // action-bar: message.deepcharter.fuel.tank_full message.deepcharter.fuel.no_room
            // action-bar: message.deepcharter.fuel.cannot_pay message.deepcharter.fuel.no_coolant_system
            // action-bar: message.deepcharter.fuel.coolant_full message.deepcharter.pad.*
            // action-bar: message.deepcharter.fuel.can_full message.deepcharter.fuel.no_can
            // action-bar: message.deepcharter.fuel.can_unreadable
            // action-bar: message.deepcharter.pad.desk.*
            player.sendOverlayMessage(refusal.get());
            return Optional.of(new Refused(TerminalRefusal.ACTION_REFUSED, handler.pageLine(player, refusal.get())));
        }
        return Optional.empty();
    }

    static Optional<TerminalRefusal> refuse(ServerPlayer player, TerminalRefusal refusal) {
        // An action refused by its own handler has told the player already.
        if (refusal != TerminalRefusal.ACTION_REFUSED) {
            // action-bar: deepcharter.terminal.refusal.*
            player.sendOverlayMessage(refusal.message());
        }
        TerminalEvents.REFUSED.invoker().onRefused(player, refusal);
        return Optional.of(refusal);
    }

    /** As {@link #refuse(ServerPlayer, TerminalRefusal)} at a terminal of {@code type}: a shut building is named. */
    private static Optional<TerminalRefusal> refuse(ServerPlayer player, TerminalType type, TerminalRefusal refusal) {
        if (refusal != TerminalRefusal.BUILDING_SHUT) {
            return refuse(player, refusal);
        }
        // action-bar: deepcharter.terminal.refusal.building_shut
        player.sendOverlayMessage(line(type, refusal));
        TerminalEvents.REFUSED.invoker().onRefused(player, refusal);
        return Optional.of(refusal);
    }

    /** What the player reads for {@code refusal} at a terminal of {@code type}: a shut building is named. */
    private static Component line(TerminalType type, TerminalRefusal refusal) {
        return refusal == TerminalRefusal.BUILDING_SHUT
                ? Component.translatable(
                        refusal.translationKey(),
                        Buildings.of(type).orElseThrow().title())
                : refusal.message();
    }

    /** Sends {@code player} the terminal as it is now, made by {@code as} into the answer it is. */
    private static void sendView(
            ServerPlayer player, BlockPos pos, Access.Granted access, UnaryOperator<TerminalView> as) {
        if (ServerPlayNetworking.canSend(player, TerminalViewPayload.TYPE)) {
            MinecraftServer server = player.level().getServer();
            Optional<TerminalFeature> feature =
                    TerminalFeatures.supply(access.type(), server, player, access.charter(), pos);
            List<Component> notices = TerminalNotices.collect(server, player, access.charter(), pos);
            PodChoice pods =
                    PodPick.serves(access.type()) ? PodPick.choice(player, pos, access.charter()) : PodChoice.NONE;
            TerminalView view = new TerminalView(pos.immutable(), access.type().id(), feature, notices, pods);
            ServerPlayNetworking.send(player, new TerminalViewPayload(as.apply(view)));
        }
    }
}
