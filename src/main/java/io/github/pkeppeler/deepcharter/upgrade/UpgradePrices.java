package io.github.pkeppeler.deepcharter.upgrade;

import io.github.pkeppeler.deepcharter.economy.Cost;
import io.github.pkeppeler.deepcharter.economy.Economy;
import io.github.pkeppeler.deepcharter.economy.Often;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** What each part the upgrade terminal sells costs a charter. */
public final class UpgradePrices {
    private static final Map<ComponentTrack, List<Cost.Charge>> PARTS = parts();

    private UpgradePrices() {}

    private static Map<ComponentTrack, List<Cost.Charge>> parts() {
        Map<ComponentTrack, List<Cost.Charge>> parts = new EnumMap<>(ComponentTrack.class);
        for (ComponentTrack track : ComponentTrack.values()) {
            if (track.source() == ComponentTrack.Source.SOLD) {
                List<Cost.Charge> tiers = new ArrayList<>();
                for (int tier = 1; tier <= track.maxTier(); tier++) {
                    tiers.add(Economy.charge(
                            "part/" + track.id() + "_" + tier,
                            Cost.Kind.LASTING,
                            Often.ONCE_A_PLAYER,
                            UpgradeTuning.DEFAULT.priceOver(track, tier, tier - 1)));
                }
                parts.put(track, List.copyOf(tiers));
            }
        }
        return parts;
    }

    /**
     * What a part of {@code tier}, 1 or more, costs over the one below it, which it trades in: a tier is sold only over
     * that one ({@link TierRefusal}).
     */
    static Cost.Charge part(ComponentTrack track, int tier) {
        List<Cost.Charge> tiers = PARTS.get(track);
        if (tiers == null || tier < 1 || tier > tiers.size()) {
            throw new IllegalArgumentException("no terminal sells " + track.id() + " " + tier);
        }
        return tiers.get(tier - 1);
    }

    /** What the terminal takes off for a part of {@code tier} that is traded in, 0 for none. */
    public static long tradeIn(ComponentTrack track, int tier) {
        return UpgradeTuning.DEFAULT.tradeInCredit(track, tier);
    }

    /** What it costs to go from a drill of tier {@code held}, 0 for none, to one of {@code tier}, a tier at a time. */
    public static long drillUpTo(int held, int tier) {
        return IntStream.rangeClosed(held + 1, tier)
                .mapToLong(each -> part(ComponentTrack.DRILL, each).dollars())
                .sum();
    }

    /** What a part of {@code tier} costs with nothing traded in. */
    public static long listed(ComponentTrack track, int tier) {
        return part(track, tier).dollars() + tradeIn(track, tier - 1);
    }
}
