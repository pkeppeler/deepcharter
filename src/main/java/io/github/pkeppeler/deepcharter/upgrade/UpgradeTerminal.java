package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterRefusal;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.FuseSale;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.terminal.PodPick;
import io.github.pkeppeler.deepcharter.terminal.TerminalAction;
import io.github.pkeppeler.deepcharter.terminal.TerminalActions;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeatures;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalWares;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * The upgrade terminal (SPEC section 7): a charter buys a part for the pod of its own that is parked at the terminal.
 * The part is paid from the charter's account, stamped for the charter, and installed at once. The part it replaces is
 * traded in: used up, for {@link UpgradeTuning#tradeInCredit} off the price (#1661). As in the original, a new hull
 * refills the hull and a new tank refills the tank. {@code PodComponents.install} alone does not: it keeps the litres
 * and the damage, because other callers need that.
 *
 * <p>A pod is parked at the terminal as {@link Terminals#parkedPods} says, and is the player's to use as
 * {@link PodComponents#mayAccess} says. Of those, it serves the one {@link PodPick#served} picks (#1657).
 *
 * <p>Which tiers it sells is {@link TierRefusal#of}: never a find set's reward (#1878), never a tier above the pod's
 * chassis cap (#1672), and each tier only over the tier below of the charter's (#1610).
 *
 * <p>Terminals have already checked distance, membership and repair when a handler here runs. The args are untrusted: the track
 * and tier are read defensively.
 */
public final class UpgradeTerminal {
    /** The action: buy the part named by {@link #TRACK_KEY} and {@link #TIER_KEY}. */
    public static final Identifier BUY = Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "upgrade_buy");
    /** The id of a {@link ComponentTrack}, such as {@code fuel_tank}. */
    public static final String TRACK_KEY = "track";
    /** An int, 1 up to the track's best tier. */
    public static final String TIER_KEY = "tier";

    private UpgradeTerminal() {}

    /** The ware id of a track's rows. */
    public static String ware(ComponentTrack track) {
        return "track:" + track.id();
    }

    static void register() {
        TerminalActions.registerOnPod(TerminalTypes.UPGRADE_TERMINAL, BUY, UpgradeTerminal::runBuy);
        for (ComponentTrack track : ComponentTrack.values()) {
            // Only map memory's line quotes the key; a line with no placeholder ignores it.
            TerminalWares.register(
                    TerminalTypes.UPGRADE_TERMINAL,
                    BUY,
                    ware(track),
                    "screen.deepcharter.upgrade.about." + track.id(),
                    Component.keybind("key.deepcharter.scanner_view"));
        }
        TerminalFeatures.register(TerminalTypes.UPGRADE_TERMINAL, UpgradeView.STREAM_CODEC, UpgradeTerminal::view);
        PodPick.register(
                TerminalTypes.UPGRADE_TERMINAL,
                (pod, charter) ->
                        charter.map(acting -> takesPartsOf(pod, acting)).orElse(false));
    }

    private sealed interface Parked {
        record Ours(PodEntity pod) implements Parked {}

        record Foreign() implements Parked {}

        record None() implements Parked {}
    }

    private static Optional<Component> runBuy(TerminalAction.Context context) {
        Optional<ComponentTrack> track = context.args().getString(TRACK_KEY).flatMap(UpgradeTerminal::trackNamed);
        Optional<Integer> tier = context.args().getInt(TIER_KEY);
        if (track.isEmpty() || tier.isEmpty()) {
            return Optional.of(UpgradeRefusal.BAD_REQUEST.message());
        }
        return buy(context.server(), context.player(), context.pos(), context.pod(), track.get(), tier.get());
    }

    private static Optional<ComponentTrack> trackNamed(String id) {
        return Arrays.stream(ComponentTrack.values())
                .filter(track -> track.id().equals(id))
                .findFirst();
    }

    /** Empty when done, or why it was refused, with nothing changed. The player must be on a charter. */
    // test-seam: a buy on the served pod without a page's press, which the upgrade tests make
    public static Optional<Component> buy(
            MinecraftServer server, ServerPlayer player, BlockPos terminal, ComponentTrack track, int tier) {
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        return buy(server, player, terminal, PodPick.served(player, terminal, charter), track, tier);
    }

    private static Optional<Component> buy(
            MinecraftServer server,
            ServerPlayer player,
            BlockPos terminal,
            Optional<PodEntity> served,
            ComponentTrack track,
            int tier) {
        if (tier < 1 || tier > track.maxTier()) {
            return Optional.of(UpgradeRefusal.BAD_REQUEST.message());
        }
        Charter charter = Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow();
        PodEntity pod;
        switch (parked(player, charter, terminal, served)) {
            case Parked.None _ -> {
                return Optional.of(UpgradeRefusal.NO_POD.message());
            }
            case Parked.Foreign _ -> {
                return Optional.of(UpgradeRefusal.NOT_YOUR_POD.message());
            }
            case Parked.Ours ours -> pod = ours.pod();
        }
        if (!pod.chassis().takes(track)) {
            return Optional.of((pod.chassis().isTug() ? UpgradeRefusal.TUG_TANK_ONLY : UpgradeRefusal.NO_NAVIGATOR_SEAT)
                    .message());
        }
        if (PodComponents.registration(pod).isEmpty()) {
            // A part there would be void, and the refill would make the purchase a repair.
            return Optional.of(UpgradeRefusal.NOT_REGISTERED.message());
        }
        // A void part of another charter counts as nothing: not the charter's to trade in, and it unlocks no tier.
        int held = PodComponents.partOf(pod, track, charter.id())
                .map(PartLabel::tier)
                .orElse(0);
        int cap = pod.chassis().cap(track);
        boolean hasNeeded = track.needs()
                .map(needs -> PodComponents.partOf(pod, needs, charter.id()).isPresent())
                .orElse(true);
        Optional<TierRefusal> refusal = TierRefusal.of(track, tier, held, cap, hasNeeded);
        if (refusal.isPresent()) {
            return Optional.of(refusal.get().message());
        }
        // Everything that can throw or refuse comes before the spend, so a charge always buys an install. A serial
        // burnt by a later refusal is harmless.
        if (!Serials.get(server).isReadable()) {
            return Optional.of(UpgradeRefusal.SERIALS_UNREADABLE.message());
        }
        ItemStack part = ComponentItems.mint(server, track, tier, charter.id());
        Optional<CharterRefusal> unpaid = Charters.spend(
                server, charter.id(), UpgradePrices.part(track, tier).price());
        if (unpaid.isPresent()) {
            return Optional.of(unpaid.get().message());
        }
        // Over a part of the charter's, the rule above leaves only the tier below to replace: it is traded in, used up
        // for the credit taken off the price (#1661), so nothing drops. With none held, what the pod may hold is a void
        // part of another charter, which is that charter's property and drops, as a unit's fit does (PartFitting).
        if (held == 0) {
            PodComponents.installAndDropReplaced(pod, part);
        } else {
            PodComponents.install(pod, part);
        }
        refill(pod, track);
        UpgradeEvents.BOUGHT.invoker().onBought(server, player, pod, track, tier);
        return Optional.empty();
    }

    /** Why: the original refills on a purchase, while an install alone keeps the litres and the damage. */
    static void refill(PodEntity pod, ComponentTrack track) {
        switch (track) {
            case HULL -> {
                // A wreck (no hull left) is a wreck for #67 to handle, and a part must not repair it.
                if (pod.hull() > 0f) {
                    pod.setHull(pod.maxHull());
                }
            }
            case FUEL_TANK -> PodFuel.fillTank(pod);
            case DRILL,
                    ENGINE,
                    RADIATOR,
                    CARGO_BAY,
                    SCANNER,
                    LIGHTS,
                    SPOIL_HOPPER,
                    BRICK_RACK,
                    BRICK_PRESS,
                    LINER,
                    SOUNDER,
                    BRACE,
                    HEAT_SHIELD,
                    COOLANT,
                    CONSOLE,
                    LOCATOR,
                    LISTENER,
                    STRONGBOX,
                    FOSSIL_SENSOR,
                    RETURN_GAUGE,
                    MAP_MEMORY,
                    MAP_ABOVE,
                    MAP_OUTLINES,
                    MAP_CREW,
                    MAP_XRAY,
                    DAMPED_HEAD,
                    SONAR_BURST -> {}
        }
    }

    /** True when a part bought by {@code charter} would count on {@code pod}: its own pod, or one not registered. */
    private static boolean takesPartsOf(PodEntity pod, Charter charter) {
        return PodComponents.registration(pod)
                .map(registration -> registration.owner().equals(charter.id()))
                .orElse(true);
    }

    /**
     * The served pod is another charter's when its registered owner is not the buyer's, even a dormant or missing owner
     * whose pod anyone may use: a part is stamped for the buyer and counts only for the owner, so one sold there would
     * be void ({@link PartFitting#check} refuses a unit by the same rule).
     */
    private static Parked parked(ServerPlayer player, Charter charter, BlockPos terminal, Optional<PodEntity> served) {
        ServerLevel level = player.level();
        List<PodEntity> parked = Terminals.parkedPods(level, terminal);
        Optional<PodEntity> ours = served.filter(pod -> takesPartsOf(pod, charter));
        if (ours.isPresent()) {
            return new Parked.Ours(ours.get());
        }
        return parked.isEmpty() ? new Parked.None() : new Parked.Foreign();
    }

    /** The view of the terminal at {@code terminal} for {@code player}, who must be on a charter. Never throws on unreadable pod data. */
    public static UpgradeView view(
            MinecraftServer server, ServerPlayer player, Optional<Charter> onCharter, BlockPos terminal) {
        Charter charter = onCharter.orElseThrow();
        List<UpgradeView.Fuse> fuses = Arrays.stream(Building.values())
                .filter(building -> Buildings.stands(server, building) && !Buildings.isAwake(server, building))
                .map(building ->
                        new UpgradeView.Fuse(building.id(), FuseSale.forSale(player.level(), charter, building)))
                .toList();
        return switch (parked(player, charter, terminal, PodPick.served(player, terminal, Optional.of(charter)))) {
            case Parked.None _ -> new UpgradeView(Optional.empty(), false, fuses);
            case Parked.Foreign _ -> new UpgradeView(Optional.empty(), true, fuses);
            case Parked.Ours ours -> {
                PodEntity pod = ours.pod();
                List<UpgradeView.Slot> slots = new ArrayList<>();
                for (ComponentTrack track : ComponentTrack.values()) {
                    slots.add(new UpgradeView.Slot(
                            track,
                            PodComponents.partOf(pod, track)
                                    .map(PartLabel::tier)
                                    .orElse(0),
                            PodComponents.effectiveTier(pod, track),
                            pod.chassis().cap(track)));
                }
                // An unowned pod is anyone's and has no serial: the screen words that.
                String serial = PodComponents.registration(pod)
                        .map(PodComponents.Registration::serial)
                        .orElse("");
                yield new UpgradeView(
                        Optional.of(new UpgradeView.Pod(
                                serial,
                                pod.chassis().id(),
                                pod.chassis().tierCap(),
                                pod.chassis().isTug(),
                                pod.chassis().hasNavigatorSeat(),
                                slots)),
                        false,
                        fuses);
            }
        };
    }
}
