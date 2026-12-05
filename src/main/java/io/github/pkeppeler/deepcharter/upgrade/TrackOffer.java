package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.TugTuning;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.IntStream;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * What the upgrade terminal offers a parked pod on one track (#1440): what is fitted, a row for each tier above it, and
 * what locks them. Every row's rule is {@link TierRefusal#of}, the one {@link UpgradeTerminal#buy} decides by, so the
 * screen and the server cannot disagree. The crafted tier 1 is never a row (ADR 0048, ADR 0053); the passive
 * listener's sold tier 1 is (#1028).
 *
 * @param track the track
 * @param slot  the pod's part on it, as the view carries it
 * @param cap   the best tier the pod's chassis works a part at
 * @param tug   true on a rescue tug (#1627): only its fuel tank track offers anything, in the tug's own litres
 * @param navigatorSeat true when the pod has a navigator seat, without which it takes no passive listener (#1028)
 */
public record TrackOffer(ComponentTrack track, UpgradeView.Slot slot, int cap, boolean tug, boolean navigatorSeat) {
    /** Why the track offers nothing to buy yet: the charter has no part of it fitted, so tier 2 waits for the unit. */
    public enum Lock {
        /** A part of the charter's is fitted: the rows follow from it. */
        NONE,
        /** Tier 2 is sold only over the crafted tier 1 (#1610), which is not fitted. */
        FIT_FIRST,
        /** The track's one tier is crafted, so there is nothing to buy. */
        CRAFT_ONLY,
        /** The track's one tier is a find set's reward (#1878): no recipe makes it and nothing sells it. */
        FIND_SET
    }

    /**
     * A tier the screen shows above what is fitted: for sale, or not and why.
     *
     * @param tier    the tier
     * @param refusal why the terminal would refuse it, or empty when it sells it
     */
    public record Row(int tier, Optional<TierRefusal> refusal) {
        /** What a row says: the rows start above the tier held and at tier 2, so no other refusal reaches one. */
        public enum State {
            FOR_SALE,
            /** Sold only over the tier below, which is not held (#1610). */
            LOCKED,
            /** Above the pod's chassis cap (#1672). */
            OVER_CAP
        }

        public Row {
            refusal.filter(r -> r.kind() == TierRefusal.Kind.CRAFTED || r.kind() == TierRefusal.Kind.NOT_AN_UPGRADE)
                    .ifPresent(r -> {
                        throw new IllegalArgumentException("a tier row is never " + r.kind() + ": tier " + tier);
                    });
        }

        public State state() {
            return refusal.map(r -> r.kind() == TierRefusal.Kind.OVER_CAP ? State.OVER_CAP : State.LOCKED)
                    .orElse(State.FOR_SALE);
        }

        public boolean forSale() {
            return refusal.isEmpty();
        }
    }

    /** The offer of {@code track} to {@code pod}. */
    public static TrackOffer of(UpgradeView.Pod pod, ComponentTrack track) {
        UpgradeView.Slot slot = pod.slots().stream()
                .filter(held -> held.track() == track)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("the view has no slot for " + track));
        return new TrackOffer(track, slot, pod.cap(), pod.tug(), pod.navigatorSeat());
    }

    /**
     * False for a track the pod cannot take, as {@code Chassis#takes} decides: on a rescue tug every track but the fuel
     * tank, and on a pod with no navigator seat the navigator's parts.
     */
    public boolean takes() {
        return tug ? track == ComponentTrack.FUEL_TANK : !track.navigators() || navigatorSeat;
    }

    /** What the pod's tank holds against a Mole's with the same part: the tug's share (TugTuning), else 1. */
    public float tankScale() {
        return tug ? TugTuning.DEFAULT.tankShare() : 1f;
    }

    /** True when the pod has a part of the track that counts: a void part does nothing, so it unlocks nothing. */
    public boolean fitted() {
        return slot.effective() > 0;
    }

    /** The tier the rules count as held: the part's when it counts, 0 for the stock part, none or a void part. */
    public int held() {
        return fitted() ? slot.installed() : 0;
    }

    /** {@link Lock#FIT_FIRST} exactly when {@link TierRefusal#of} refuses tier 2 for want of the unit. */
    public Lock lock() {
        if (!takes() || !track.crafted()) {
            return Lock.NONE;
        }
        if (track.maxTier() == 1) {
            return fitted()
                    ? Lock.NONE
                    : track.source() == ComponentTrack.Source.FIND_SET ? Lock.FIND_SET : Lock.CRAFT_ONLY;
        }
        boolean wantsUnit = TierRefusal.of(track, 2, held(), cap)
                .filter(refusal -> refusal.kind() == TierRefusal.Kind.SKIPS_TIER && held() == 0)
                .isPresent();
        return wantsUnit ? Lock.FIT_FIRST : Lock.NONE;
    }

    /**
     * A row for each tier above the one held, from the first sold tier (2, or the listener's 1), up to the first one
     * over the cap: that one names the chassis that takes it, and the tiers past it would say no more.
     */
    public List<Row> rows() {
        if (!takes()) {
            return List.of();
        }
        int last = Math.min(track.maxTier(), cap + 1);
        return IntStream.rangeClosed(Math.max(track.firstSoldTier(), held() + 1), last)
                .mapToObj(tier -> new Row(tier, TierRefusal.of(track, tier, held(), cap)))
                .toList();
    }

    /** The next tier up from the one held, from the first sold tier; empty when the top tier is held. */
    public Optional<Integer> next() {
        int tier = Math.max(track.firstSoldTier(), held() + 1);
        return tier <= track.maxTier() ? Optional.of(tier) : Optional.empty();
    }

    /** What the pod has on the track: a tier, the stock part, or nothing. */
    public Component fittedLine() {
        if (slot.installed() == 0) {
            return Component.translatable(
                    UpgradeTuning.DEFAULT.hasStock(track)
                            ? "screen.deepcharter.upgrade.fitted.stock"
                            : "screen.deepcharter.upgrade.fitted.none");
        }
        MutableComponent line = Component.translatable("screen.deepcharter.upgrade.fitted", slot.installed())
                .append(capped(slot.installed()));
        return fitted() ? line : line.append(Component.translatable("screen.deepcharter.upgrade.void"));
    }

    /**
     * What the next tier does, in numbers ({@link UpgradeStat#gains}), against what the pod works at now; that the pod
     * holds the best tier its chassis works (#1672); or that the top tier is fitted. Empty while the track is locked.
     */
    public Optional<Component> nextLine() {
        if (!takes()) {
            return Optional.of(Component.translatable(
                    tug ? "screen.deepcharter.upgrade.tug_tank_only" : "screen.deepcharter.upgrade.no_navigator_seat"));
        }
        if (lock() != Lock.NONE) {
            return Optional.empty();
        }
        Optional<Integer> next = next();
        if (next.isEmpty()) {
            return Optional.of(Component.translatable("screen.deepcharter.upgrade.top"));
        }
        int tier = next.get();
        if (tier > cap) {
            return Optional.of(Component.translatable("screen.deepcharter.upgrade.top_here", cap));
        }
        return Optional.of(Component.translatable(
                "screen.deepcharter.upgrade.next",
                tier,
                UpgradeStat.gains(track, slot.effective(), tier, tankScale())));
    }

    /** What unlocks the track, naming its crafted unit; empty when it is not locked. */
    public Optional<Component> lockLine() {
        return lockLine("");
    }

    /** {@link #lockLine} in fewer words, for a row too narrow for it. */
    public Optional<Component> lockLineShort() {
        return lockLine("_short");
    }

    private Optional<Component> lockLine(String wording) {
        return switch (lock()) {
            case NONE -> Optional.empty();
            case FIT_FIRST ->
                Optional.of(
                        Component.translatable("screen.deepcharter.upgrade.locked.fit_first" + wording, unitName()));
            case CRAFT_ONLY ->
                Optional.of(
                        Component.translatable("screen.deepcharter.upgrade.locked.craft_only" + wording, unitName()));
            case FIND_SET ->
                Optional.of(Component.translatable(
                        "screen.deepcharter.upgrade.locked.find_set" + wording, findSetLayer(), unitName()));
        };
    }

    /** The layer whose whole find set gives this reward track's unit: the strongbox layer 2's, the sensor layer 3's. */
    private int findSetLayer() {
        return (track == ComponentTrack.STRONGBOX ? FindKind.COLONY_RELICS : FindKind.FOSSILS).layer();
    }

    private String unitName() {
        return Component.translatable(PartUnits.unit(track).getDescriptionId())
                .getString()
                .toUpperCase(Locale.ROOT);
    }

    /** The "works as tier N" note for a part of {@code tier}, or nothing when the chassis works it in full. */
    public Component capped(int tier) {
        return tier > cap ? Component.translatable("screen.deepcharter.upgrade.capped", cap) : Component.empty();
    }
}
