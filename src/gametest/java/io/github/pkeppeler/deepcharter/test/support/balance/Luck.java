package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.test.support.balance.ZoneOre.Ware;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * One charter's luck with cave walls: the ores of real caves of the survey, in the order a pilot came to them, a cave
 * drawn at random each time. {@link Dive} counts what a wall holds on average, which cannot show that gold comes in
 * seams; with this it takes the ores one by one. The same seed gives the same luck.
 */
public final class Luck {
    /** (A) Ores a pilot takes from one look round: about a hold, so they weigh a whole haul against each other. */
    static final int LOOK = 8;

    private final Map<String, List<CaveWalk.Cave>> caves;
    private final int seenPerTaken;
    private final Random random;
    private final Map<String, Deque<Ware>> ahead = new HashMap<>();
    private final Map<String, Deque<Ware>> chosen = new HashMap<>();

    Luck(Map<String, List<CaveWalk.Cave>> caves, int seenPerTaken, long seed) {
        this.caves = caves;
        this.seenPerTaken = seenPerTaken;
        this.random = new Random(seed);
    }

    /** The next ore the pilot takes off a wall of {@code zone}. */
    Ware next(ZoneOre zone, Prices prices) {
        Deque<Ware> takes = chosen.computeIfAbsent(zone.name(), name -> new ArrayDeque<>());
        if (takes.isEmpty()) {
            List<Ware> look = new ArrayList<>();
            while (look.size() < LOOK * seenPerTaken) {
                look.add(nextInSight(zone, prices));
            }
            look.stream()
                    .sorted(Comparator.comparingDouble(Ware::value).reversed())
                    .limit(LOOK)
                    .forEach(takes::add);
        }
        return takes.remove();
    }

    private Ware nextInSight(ZoneOre zone, Prices prices) {
        for (Ware find : zone.finds()) {
            if (random.nextDouble() < find.share()) {
                return find;
            }
        }
        Deque<Ware> cave = ahead.computeIfAbsent(zone.name(), name -> new ArrayDeque<>());
        while (cave.isEmpty()) {
            List<CaveWalk.Cave> all = caves.getOrDefault(zone.name(), List.of());
            if (all.isEmpty()) {
                throw new IllegalStateException("the survey flew no cave of " + zone.name());
            }
            for (byte type : all.get(random.nextInt(all.size())).ores) {
                cave.add(ZoneOre.ware(OreType.values()[type], 1, prices));
            }
        }
        return cave.remove();
    }
}
