package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.economy.EconomyEntry;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import java.util.Map;
import java.util.TreeMap;

/**
 * What a mistake costs, in minutes of digging in the layer where it happens. The range those minutes have to stay in is
 * #2316's third hard question, and belongs here.
 */
public final class Stakes {
    private Stakes() {}

    /** The minutes that {@code entry} takes to earn back, by layer, from the first where it happens. */
    public static Map<Integer, Double> minutes(EconomyEntry entry, Rule.Loss loss) {
        Map<Integer, Double> minutes = new TreeMap<>();
        for (int layer = loss.layer(); layer <= CampaignBands.lastLayer(); layer++) {
            Dive dive = Dives.of(layer);
            minutes.put(layer, entry.dollars() / dive.net() * dive.seconds() / 60);
        }
        return minutes;
    }
}
