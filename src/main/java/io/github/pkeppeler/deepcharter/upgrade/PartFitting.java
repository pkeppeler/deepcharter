package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Fits a unit (see {@link PartUnits}): using one on a pod of the player's own charter
 * installs a tier 1 part of its track, stamped for the charter, as a purchase at the upgrade terminal would, and uses the unit up. A new hull
 * refills the hull and a new tank the tank, as a purchase does. It is an entity-use event, like the fuel and the tow cable, so
 * {@code PodEntity.interact} stays the mount's.
 *
 * <p>Every check comes before the change, so a refused use changes nothing and keeps the unit. A pod that already holds a part of the track for
 * the charter, a bought tier 1 of an old world or a better one, refuses the unit and keeps its part.
 */
public final class PartFitting {
    /** Why a unit would not fit. */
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
        /** The pod has a part of this track that works for the charter; a unit is tier 1 and replaces nothing. */
        ALREADY_FITTED,
        /** A unit of tier 2 or more (#1653) goes over the tier below it, which the pod does not have. */
        NEEDS_TIER_BELOW,
        /** A unit of a tier above what the pod's chassis takes. */
        OVER_CHASSIS_CAP,
        /** The world's saved serials are of a version this build cannot read, so no part can be numbered. */
        SERIALS_UNREADABLE;

        public Component message(ComponentTrack track) {
            return message(track, 1);
        }

        /**
         * The line for a unit of {@code tier}: the part, the tier below and the unit's tier, so a refusal of a tiered
         * unit (#1653) names the tier it needs and how to fit it.
         */
        public Component message(ComponentTrack track, int tier) {
            return Component.translatable(
                    "message.deepcharter.upgrade.fitting.refusal." + name().toLowerCase(Locale.ROOT),
                    Component.translatable("item.deepcharter.part_" + track.id()),
                    tier - 1,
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
        Optional<ComponentTrack> unit = PartUnits.trackOf(stack);
        if (!(entity instanceof PodEntity pod) || unit.isEmpty() || player.isSpectator()) {
            return InteractionResult.PASS;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            // The client guesses a hit and the server settles it.
            return InteractionResult.SUCCESS;
        }
        ComponentTrack track = unit.get();
        int tier = PartUnits.tierOf(stack);
        Optional<Refusal> refusal = check(serverPlayer, pod, track, tier);
        if (refusal.isPresent()) {
            // action-bar: message.deepcharter.upgrade.fitting.refusal.*
            serverPlayer.sendOverlayMessage(refusal.get().message(track, tier));
            return InteractionResult.FAIL;
        }
        // The unit goes first: a listener that throws after the fit must not leave a fitted pod and a kept unit.
        stack.consume(1, player);
        fit(serverPlayer, pod, track, tier);
        serverPlayer.sendOverlayMessage(Component.translatable(
                "message.deepcharter.upgrade.fitting.fitted",
                Component.translatable("item.deepcharter.part_" + track.id()),
                tier));
        return InteractionResult.SUCCESS;
    }

    /**
     * Why a unit of {@code track} and {@code tier} would not fit {@code pod} for {@code player}, if it would not. A
     * tier 1 unit fits where the pod has no working part of the track; a unit of tier 2 or more (#1653) fits over a
     * working part of the tier below it, within the chassis's cap. Server only; changes nothing.
     */
    public static Optional<Refusal> check(ServerPlayer player, PodEntity pod, ComponentTrack track, int tier) {
        MinecraftServer server = player.level().getServer();
        if (!Charters.isReadable(server)) {
            return Optional.of(Refusal.CHARTERS_UNREADABLE);
        }
        Optional<Charter> charter = Charters.readableCharterOf(server, player.getUUID());
        if (charter.isEmpty()) {
            return Optional.of(Refusal.NO_CHARTER);
        }
        if (!pod.chassis().takes(track)) {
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
        Optional<Refusal> tierRefusal = tierRefusal(
                pod, track, PodComponents.partOf(pod, track, charter.get().id()), tier);
        if (tierRefusal.isPresent()) {
            return tierRefusal;
        }
        if (!Serials.get(server).isReadable()) {
            return Optional.of(Refusal.SERIALS_UNREADABLE);
        }
        return Optional.empty();
    }

    /**
     * Why a unit of {@code tier} does not go over {@code fitted}, the pod owner's part of {@code track}: the part of
     * {@link #check} that reads only what the client has too, so its prediction uses the same rule.
     */
    public static Optional<Refusal> tierRefusal(
            PodEntity pod, ComponentTrack track, Optional<PartLabel> fitted, int tier) {
        if (tier == 1) {
            return fitted.map(part -> Refusal.ALREADY_FITTED);
        }
        if (tier > Math.min(track.maxTier(), pod.chassis().tierCap())) {
            return Optional.of(Refusal.OVER_CHASSIS_CAP);
        }
        if (fitted.map(part -> part.tier() >= tier).orElse(false)) {
            return Optional.of(Refusal.ALREADY_FITTED);
        }
        if (fitted.map(part -> part.tier() != tier - 1).orElse(true)) {
            return Optional.of(Refusal.NEEDS_TIER_BELOW);
        }
        return Optional.empty();
    }

    /**
     * Fits a part of {@code track} and {@code tier}, for a unit the caller has already taken from the player; only
     * after {@link #check}. The pod screen ({@code PodMenu}) and the right-click shortcut both fit through here. Fires
     * {@link UpgradeEvents#FITTED} after the change. The only part {@link #check} lets it replace is a void one of
     * another charter: that drops as an item, because it is that charter's property, not a trade-in (#1661).
     */
    public static void fit(ServerPlayer player, PodEntity pod, ComponentTrack track, int tier) {
        MinecraftServer server = player.level().getServer();
        CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                .orElseThrow()
                .id();
        ItemStack part = ComponentItems.mint(server, track, tier, charter);
        if (tier == 1) {
            PodComponents.installAndDropReplaced(pod, part);
        } else {
            // A unit over the tier below trades that part in, as the terminal's sale does (#1653).
            PodComponents.install(pod, part);
        }
        UpgradeTerminal.refill(pod, track);
        Pods.became(pod, PodReason.FITTED);
        UpgradeEvents.FITTED.invoker().onFitted(server, player, pod, track, tier);
    }
}
