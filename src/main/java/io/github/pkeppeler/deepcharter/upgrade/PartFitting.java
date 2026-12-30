package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodReason;
import io.github.pkeppeler.deepcharter.pod.Pods;
import io.github.pkeppeler.deepcharter.pod.Serials;
import java.util.Locale;
import java.util.Optional;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Fits a part by hand: a unit (see {@link PartUnits}) or a part item that lies loose (a scrapped wreck drops its parts,
 * #2482). Using one on a pod of the player's own charter installs it, stamped for the charter, and uses it up. A unit
 * takes the next serial; a part keeps its label. A unit's new hull refills the hull and its new tank the tank, as a
 * purchase does. A loose part carries nothing in: the pod keeps its litres, up to the new tank's size, and its damage.
 * It is an entity-use event, like the fuel and the tow cable, so {@code PodEntity.interact} stays the mount's.
 *
 * <p>Every check comes before the change, so a refused use changes nothing and keeps the item. A unit climbs the ladder
 * as a sale does, and uses up the part under it (#1661). A part item was paid for already, so it goes over any lower
 * tier, which goes back to the player ({@link #fit}). A part of another charter fits nothing.
 */
public final class PartFitting {
    /** Why a unit or a loose part would not fit. */
    public enum Refusal {
        /** The saved charters are of a version this build cannot read, so nobody's ownership can be checked. */
        CHARTERS_UNREADABLE,
        /** The player is on no charter, so a part would be stamped for nobody. */
        NO_CHARTER,
        /** The pod is a rescue tug, which takes a fuel tank and no other part (#1627). */
        TUG_TANK_ONLY,
        /** A navigator's part (the passive listener, the fossil sensor) on a pod with no navigator seat (#1878). */
        NO_NAVIGATOR_SEAT,
        /** The pod has no owner: a part in it would be void. */
        NOT_REGISTERED,
        /** The pod belongs to another charter. */
        NOT_YOUR_POD,
        /** The part is stamped for another charter, so it would be void here. */
        FOREIGN_PART,
        /** The pod has a part of this track that works for the charter, and a unit does not go over it. */
        ALREADY_FITTED,
        /** A loose part that is no better than the pod's part of its track. */
        NOT_BETTER,
        /** A part that works over another ({@link ComponentTrack#needs}) on a pod without that one. */
        NEEDS_PART,
        /** A unit of tier 2 or more (#1653) goes over the tier below it, which the pod does not have. */
        NEEDS_TIER_BELOW,
        /** A unit of a tier above what the pod's chassis takes. */
        OVER_CHASSIS_CAP,
        /** The world's saved serials are of a version this build cannot read, so no part can be numbered. */
        SERIALS_UNREADABLE;

        /** The line for {@code part} refused on {@code pod}. */
        public Component message(PodEntity pod, Fittable part) {
            int tier = this == NOT_BETTER
                    ? PodComponents.partOf(pod, part.track())
                            .map(PartLabel::tier)
                            .orElse(part.tier())
                    : part.tier();
            return message(part.track(), tier);
        }

        /**
         * The line for a unit of {@code tier}: the part, the tier below and the unit's tier, so a refusal of a tiered
         * unit (#1653) names the tier it needs and how to fit it. For {@link #NOT_BETTER} the tier is the pod's. One
         * over the chassis' cap names the smallest chassis that takes it.
         */
        public Component message(ComponentTrack track, int tier) {
            Optional<Chassis> takes = this == OVER_CHASSIS_CAP ? Chassis.smallestTaking(track, tier) : Optional.empty();
            return Component.translatable(
                    "message.deepcharter.upgrade.fitting.refusal." + name().toLowerCase(Locale.ROOT)
                            + (this == OVER_CHASSIS_CAP && takes.isEmpty() ? ".none" : ""),
                    Component.translatable("item.deepcharter.part_" + track.id()),
                    tier - 1,
                    tier,
                    track.needs()
                            .map(needs -> Component.translatable("item.deepcharter.part_" + needs.id()))
                            .orElseGet(Component::empty),
                    takes.map(TierRefusal::chassisName).orElseGet(Component::empty));
        }
    }

    /**
     * What a stack would put on a pod: the track and tier, and the label of a part item (empty for a unit, which is
     * stamped when it is fitted).
     */
    public record Fittable(ComponentTrack track, int tier, Optional<PartLabel> label) {
        /** Empty for a stack that fits nothing, such as a part item with no label. */
        public static Optional<Fittable> of(ItemStack stack) {
            return PartUnits.trackOf(stack)
                    .map(track -> new Fittable(track, PartUnits.tierOf(stack), Optional.empty()))
                    .or(() -> ComponentItems.labelOf(stack)
                            .map(label -> new Fittable(
                                    ComponentItems.trackOf(stack).orElseThrow(), label.tier(), Optional.of(label))));
        }
    }

    /** The charter's own part that a loose one took the place of: its tier, and whether it went into the pack. */
    public record Replaced(int tier, boolean inPack) {
        /** The line that says what {@code track} now has, and where the old part is. */
        public Component message(ComponentTrack track, int fitted) {
            return Component.translatable(
                    inPack
                            ? "message.deepcharter.upgrade.fitting.swapped"
                            : "message.deepcharter.upgrade.fitting.swapped_at_feet",
                    Component.translatable("item.deepcharter.part_" + track.id()),
                    fitted,
                    tier);
        }
    }

    private PartFitting() {}

    static void init() {
        UseEntityCallback.EVENT.register(PartFitting::onUse);
    }

    private static InteractionResult onUse(
            Player player, Level level, InteractionHand hand, Entity entity, EntityHitResult hit) {
        ItemStack stack = player.getItemInHand(hand);
        Optional<Fittable> held = Fittable.of(stack);
        if (!(entity instanceof PodEntity pod) || held.isEmpty() || player.isSpectator() || !player.isAlive()) {
            return InteractionResult.PASS;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            // The client guesses a hit and the server settles it.
            return InteractionResult.SUCCESS;
        }
        Fittable part = held.get();
        Optional<Refusal> refusal = check(serverPlayer, pod, part);
        if (refusal.isPresent()) {
            // action-bar: message.deepcharter.upgrade.fitting.refusal.*
            serverPlayer.sendOverlayMessage(refusal.get().message(pod, part));
            return InteractionResult.FAIL;
        }
        // The item goes first: a listener that throws after the fit must not leave a fitted pod and a kept item.
        stack.consume(1, player);
        Component line = fit(serverPlayer, pod, part)
                .map(old -> old.message(part.track(), part.tier()))
                .orElseGet(() -> Component.translatable(
                        "message.deepcharter.upgrade.fitting.fitted",
                        Component.translatable(
                                "item.deepcharter.part_" + part.track().id()),
                        part.tier()));
        // action-bar: message.deepcharter.upgrade.fitting.fitted message.deepcharter.upgrade.fitting.swapped
        // action-bar: message.deepcharter.upgrade.fitting.swapped_at_feet
        serverPlayer.sendOverlayMessage(line);
        return InteractionResult.SUCCESS;
    }

    /**
     * Why {@code part} would not fit {@code pod} for {@code player}, if it would not ({@link #tierRefusal} has the
     * rules of tiers). Server only; changes nothing.
     */
    public static Optional<Refusal> check(ServerPlayer player, PodEntity pod, Fittable part) {
        MinecraftServer server = player.level().getServer();
        if (!Charters.isReadable(server)) {
            return Optional.of(Refusal.CHARTERS_UNREADABLE);
        }
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        if (charter.isEmpty()) {
            return Optional.of(Refusal.NO_CHARTER);
        }
        if (!pod.chassis().takes(part.track())) {
            return Optional.of(pod.chassis().isTug() ? Refusal.TUG_TANK_ONLY : Refusal.NO_NAVIGATOR_SEAT);
        }
        Optional<PodComponents.Registration> registration = PodComponents.registration(pod);
        if (registration.isEmpty()) {
            return Optional.of(Refusal.NOT_REGISTERED);
        }
        // Stricter than PodComponents.mayAccess on purpose: the part is stamped for the fitter's charter and counts
        // only for the pod's owner, so a pod of a dormant or gone owner (anyone's by mayAccess) must not be fitted by
        // an outsider, who would fit a void part.
        if (!registration.get().owner().equals(charter.get().id())) {
            return Optional.of(Refusal.NOT_YOUR_POD);
        }
        Optional<Refusal> tierRefusal = tierRefusal(pod, part, charter.get().id());
        if (tierRefusal.isPresent()) {
            return tierRefusal;
        }
        // A part item has its serial already.
        if (part.label().isEmpty() && !Serials.get(server).isReadable()) {
            return Optional.of(Refusal.SERIALS_UNREADABLE);
        }
        return Optional.empty();
    }

    /**
     * Why {@code part} does not go on {@code pod}, owned by {@code owner}: the part of {@link #check} that reads only
     * what the client has too, so its prediction uses the same rule. A tier 1 unit fits where the pod has no working
     * part of the track, and a unit of tier 2 or more (#1653) over the tier below it. A part item goes over any lower
     * tier. Neither goes above the chassis's cap.
     */
    public static Optional<Refusal> tierRefusal(PodEntity pod, Fittable part, CharterId owner) {
        ComponentTrack track = part.track();
        int tier = part.tier();
        Optional<PartLabel> fitted = PodComponents.partOf(pod, track, owner);
        boolean loose = part.label().isPresent();
        if (part.label().map(label -> !label.charter().equals(owner)).orElse(false)) {
            return Optional.of(Refusal.FOREIGN_PART);
        }
        if (!loose && tier == 1) {
            return fitted.map(held -> Refusal.ALREADY_FITTED);
        }
        if (tier > pod.chassis().cap(track)) {
            return Optional.of(Refusal.OVER_CHASSIS_CAP);
        }
        if (fitted.map(held -> held.tier() >= tier).orElse(false)) {
            return Optional.of(loose ? Refusal.NOT_BETTER : Refusal.ALREADY_FITTED);
        }
        if (!loose && fitted.map(held -> held.tier() != tier - 1).orElse(true)) {
            return Optional.of(Refusal.NEEDS_TIER_BELOW);
        }
        boolean missing = track.needs()
                .map(needs -> PodComponents.partOf(pod, needs, owner).isEmpty())
                .orElse(false);
        return loose && missing ? Optional.of(Refusal.NEEDS_PART) : Optional.empty();
    }

    /**
     * Fits {@code part}, taken from the player by the caller; only after {@link #check}. The pod screen
     * ({@code PodMenu}) and the right-click shortcut both fit through here. Fires {@link UpgradeEvents#FITTED} after
     * the change. A unit over the tier below trades that part in, used up (#1661). A loose part moves the charter's own
     * property, so the part under it goes to the player's pack, or to their feet when the pack is full. A void part of
     * another charter drops at the pod in either case. Returns what became of the charter's own part under a loose one.
     */
    public static Optional<Replaced> fit(ServerPlayer player, PodEntity pod, Fittable part) {
        MinecraftServer server = player.level().getServer();
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        ComponentTrack track = part.track();
        ItemStack stack = part.label()
                .map(label -> ComponentItems.stackOf(track, label))
                .orElseGet(() -> ComponentItems.mint(server, track, part.tier(), charter));
        Optional<Replaced> replaced = Optional.empty();
        if (part.label().isPresent()) {
            Optional<PartLabel> under = PodComponents.install(pod, stack);
            replaced = under.filter(old -> old.charter().equals(charter))
                    .map(old -> new Replaced(old.tier(), handBack(player, track, old)));
            under.filter(old -> !old.charter().equals(charter))
                    .ifPresent(old -> PodComponents.dropPart(pod, track, old));
        } else if (part.tier() == 1) {
            PodComponents.installAndDropReplaced(pod, stack);
        } else {
            // A unit over the tier below trades that part in, as the terminal's sale does (#1653).
            PodComponents.install(pod, stack);
        }
        // A loose part may have been on a pod before, so filling it again would make fuel and repairs from nothing.
        if (part.label().isEmpty()) {
            UpgradeTerminal.refill(pod, track);
        }
        Pods.became(pod, PodReason.FITTED);
        UpgradeEvents.FITTED.invoker().onFitted(server, player, pod, track, part.tier());
        return replaced;
    }

    /** Puts the part in {@code player}'s pack, or drops it at their feet to lie until picked up. True for the pack. */
    private static boolean handBack(ServerPlayer player, ComponentTrack track, PartLabel label) {
        ItemStack stack = ComponentItems.stackOf(track, label);
        // Asked first: a creative player's add to a full pack takes the stack and keeps nothing.
        int free = player.getInventory().getFreeSlot();
        if (free >= 0) {
            player.getInventory().add(free, stack);
            return true;
        }
        ItemEntity lying = player.spawnAtLocation(player.level(), stack);
        if (lying != null) {
            lying.setUnlimitedLifetime();
        }
        return false;
    }
}
