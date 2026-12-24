package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.ore.OreType;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the pilots of {@link CaveSurvey} met in one zone, as the committed survey holds it.
 *
 * @param rows  rows of the zone that the pilots went down
 * @param bored the rows of those that were rock to bore
 * @param caves caves the bores opened
 * @param flown blocks flown in those caves from one seam to the next
 * @param danger what hurt them on the way
 * @param ores  the ores taken off their walls
 */
public record CaveOre(long rows, long bored, long caves, long flown, Danger danger, Map<OreType, Long> ores) {
    /**
     * What a zone does to a hull, counted. A pilot who takes every ore in sight met it, so the counts of taking ore are
     * for each ore taken.
     *
     * @param gasBored   pockets set off by boring down
     * @param gasTaking  pockets set off by taking ore off walls
     * @param lavaBored  rows that opened lava
     * @param lavaTaking slabs that opened lava, bored for ore on walls
     * @param blocksBored  lava blocks in those rows and round them
     * @param blocksTaking the same for those slabs
     * @param slabsTaking  slabs drilled for ore on walls
     * @param falls      drops from a bore into a cave that hurt a pod with no rotor on
     * @param fallen     the blocks of all of those
     */
    public record Danger(
            long gasBored,
            long gasTaking,
            long lavaBored,
            long lavaTaking,
            long blocksBored,
            long blocksTaking,
            long slabsTaking,
            long falls,
            long fallen) {}

    static List<String> lines(String zone, CaveWalk.Tally tally) {
        List<String> lines = new ArrayList<>();
        lines.add("%s rows %d".formatted(zone, tally.rows));
        lines.add("%s bored %d".formatted(zone, tally.rock));
        lines.add("%s caves %d".formatted(zone, tally.caves.size()));
        lines.add("%s flown %d".formatted(zone, tally.flown));
        lines.add("%s gas bored %d".formatted(zone, tally.bored.gas));
        lines.add("%s gas taking %d".formatted(zone, tally.taking.gas));
        lines.add("%s lava bored %d".formatted(zone, tally.bored.lava));
        lines.add("%s lava taking %d".formatted(zone, tally.taking.lava));
        lines.add("%s lava blocks bored %d".formatted(zone, tally.bored.lavaBlocks));
        lines.add("%s lava blocks taking %d".formatted(zone, tally.taking.lavaBlocks));
        lines.add("%s slabs taking %d".formatted(zone, tally.taking.slabs));
        lines.add("%s falls %d".formatted(zone, tally.falls));
        lines.add("%s fallen %d".formatted(zone, tally.fallen));
        for (OreType type : OreType.values()) {
            if (tally.ores[type.ordinal()] > 0) {
                lines.add("%s ore %s %d".formatted(zone, type.itemId().getPath(), tally.ores[type.ordinal()]));
            }
        }
        return lines;
    }

    /** The survey of {@code zone} from the committed file's lines. */
    static CaveOre parse(String zone, List<String> lines) {
        Map<String, Long> numbers = new HashMap<>();
        for (String line : lines) {
            if (line.startsWith(zone + " ")) {
                int last = line.lastIndexOf(' ');
                numbers.put(line.substring(zone.length() + 1, last), Long.parseLong(line.substring(last + 1)));
            }
        }
        Map<OreType, Long> ores = new EnumMap<>(OreType.class);
        for (OreType type : OreType.values()) {
            Long count = numbers.get("ore " + type.itemId().getPath());
            if (count != null) {
                ores.put(type, count);
            }
        }
        return new CaveOre(
                need(numbers, zone, "rows"),
                need(numbers, zone, "bored"),
                need(numbers, zone, "caves"),
                need(numbers, zone, "flown"),
                new Danger(
                        need(numbers, zone, "gas bored"),
                        need(numbers, zone, "gas taking"),
                        need(numbers, zone, "lava bored"),
                        need(numbers, zone, "lava taking"),
                        need(numbers, zone, "lava blocks bored"),
                        need(numbers, zone, "lava blocks taking"),
                        need(numbers, zone, "slabs taking"),
                        need(numbers, zone, "falls"),
                        need(numbers, zone, "fallen")),
                ores);
    }

    private static long need(Map<String, Long> numbers, String zone, String what) {
        Long number = numbers.get(what);
        if (number == null) {
            throw new IllegalStateException("balance/" + BalanceFiles.CAVE_ORE + " has no '" + zone + " " + what
                    + "' line: run tools/balance.sh --survey");
        }
        return number;
    }

    long total() {
        return ores.values().stream().mapToLong(Long::longValue).sum();
    }
}
