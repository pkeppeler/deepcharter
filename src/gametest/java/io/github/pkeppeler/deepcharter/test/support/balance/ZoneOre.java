package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.creature.LimpetTuning;
import io.github.pkeppeler.deepcharter.economy.Gain;
import io.github.pkeppeler.deepcharter.layer.Beat;
import io.github.pkeppeler.deepcharter.layer.BeatTuning;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HotRock;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What a pilot meets in one zone: the ore in the rock, from the zone's fill, and the ore on cave walls, from the
 * committed survey.
 *
 * @param rockShare  the share of rows on the way down that are rock to bore; the rest is open cave to drop through
 * @param wallPerRow ores on cave walls that a pilot passes for each row they go down
 * @param flownPerOre blocks flown from one of those to the next
 * @param slabsPerOre slabs drilled for each of those: less than one where a slab holds several
 * @param danger     what hurts a pod here, as often as the survey met it
 * @param inRock     each ware in the rock, by its chance for one block
 * @param onWalls    each ware on cave walls, by its share of what is passed there
 * @param finds      the finds of {@code onWalls}
 */
record ZoneOre(
        String name,
        double rockShare,
        double wallPerRow,
        double flownPerOre,
        double slabsPerOre,
        Danger danger,
        List<Ware> inRock,
        List<Ware> onWalls,
        List<Ware> finds,
        boolean companyRock) {
    /**
     * How often a pod is struck.
     *
     * @param gasPerRow   gas pockets set off for each row gone down
     * @param gasPerOre   the same for each ore taken off a wall
     * @param lavaPerRow  openings of lava for each row gone down
     * @param lavaPerOre  the same for each ore taken off a wall
     * @param blocksPerRow lava blocks to quench for each row gone down
     * @param blocksPerOre the same for each ore taken off a wall
     * @param fallsPerRow drops into a cave that hurt with no rotor on, for each row gone down
     * @param fallBlocks  the blocks of one of those, on average
     * @param limpetChance the chance that one roll of the drilling draws a limpet, 0 where the caverns are dry
     * @param hotRock     whether the layer's own rock is hot to cut ({@link HotRock}): it is in every slab
     * @param crystal     the crystal under a drill here and what it wakes
     * @param beatSeconds seconds from one beat to the next in the zone's bone ({@link Beat}), 0 where nothing beats
     */
    record Danger(
            double gasPerRow,
            double gasPerOre,
            double lavaPerRow,
            double lavaPerOre,
            double blocksPerRow,
            double blocksPerOre,
            double fallsPerRow,
            double fallBlocks,
            double limpetChance,
            boolean hotRock,
            Crystal crystal,
            double beatSeconds) {
        static final Danger NONE = new Danger(0, 0, 0, 0, 0, 0, 0, 0, 0, false, Crystal.NONE, 0);

        /** This where no limpet comes to a drill. */
        Danger withoutLimpets() {
            return new Danger(
                    gasPerRow,
                    gasPerOre,
                    lavaPerRow,
                    lavaPerOre,
                    blocksPerRow,
                    blocksPerOre,
                    fallsPerRow,
                    fallBlocks,
                    0,
                    hotRock,
                    crystal,
                    beatSeconds);
        }

        /** This where crystal is as slow under a damped head, and wakes nothing. */
        Danger withoutListeners() {
            return new Danger(
                    gasPerRow,
                    gasPerOre,
                    lavaPerRow,
                    lavaPerOre,
                    blocksPerRow,
                    blocksPerOre,
                    fallsPerRow,
                    fallBlocks,
                    limpetChance,
                    hotRock,
                    new Crystal(crystal.share(), 0, 0),
                    beatSeconds);
        }

        private static Danger of(String zone, CaveOre caves) {
            CaveOre.Danger met = caves.danger();
            double ores = Math.max(1, caves.total());
            // A zone can hold more rock than rows (see rockShare), and each row is gone down once.
            double rows = Math.max(caves.rows(), caves.bored());
            return new Danger(
                    met.gasBored() / rows,
                    met.gasTaking() / ores,
                    met.lavaBored() / rows,
                    met.lavaTaking() / ores,
                    met.blocksBored() / rows,
                    met.blocksTaking() / ores,
                    met.falls() / rows,
                    met.falls() == 0 ? 0 : met.fallen() / (double) met.falls(),
                    chanceOfLimpet(zone),
                    HotRock.is(LayerBlocks.layerGround(layerOf(zone)).defaultBlockState()),
                    Crystal.of(zone),
                    beatSeconds(zone));
        }

        private static double beatSeconds(String zone) {
            int index = EarlyRunModel.zoneNames(Beat.LAYER).indexOf(zone);
            return index < 0 ? 0 : BeatTuning.DEFAULT.periods().get(index) / 20.0;
        }
    }

    /**
     * Crystal under a drill and the Listeners it wakes (#928), as a pod that bores straight down through real terrain
     * met them: {@code ListenerStandsTest} measures both, with {@code DEEPCHARTER_LISTENER_DIGS} set. The figures are
     * of 32 minutes on four grounds a zone (2026-12-27), which woke 8, 2 and 2 in 25, 23 and 26 minutes of drilling.
     * With a damped head, measured before the last change to where they stand, it was 1, 0 and 2.
     *
     * @param share  the share of the drill's time that is in crystal, with no damped head
     * @param woken  Listeners that a minute of drilling wakes
     * @param damped the same with a damped head
     */
    record Crystal(double share, double woken, double damped) {
        static final Crystal NONE = new Crystal(0, 0, 0);
        /** The Lattice's zones, from the top. */
        private static final List<Crystal> LATTICE =
                List.of(new Crystal(0.16, 0.32, 0.04), new Crystal(0.45, 0.09, 0), new Crystal(0.11, 0.08, 0.08));

        static final int LAYER = 5;

        private static Crystal of(String zone) {
            int index = EarlyRunModel.zoneNames(LAYER).indexOf(zone);
            return index < 0 ? NONE : LATTICE.get(index);
        }
    }

    /**
     * Something the hold takes: an ore or a find, with what it sells for at the colony, its mass and how common
     * it is.
     */
    record Ware(double value, float mass, @Nullable OreType ore, Gain.Ware sale, double share) {
        Ware times(double factor) {
            return new Ware(value, mass, ore, sale, share * factor);
        }
    }

    static ZoneOre load(String name, List<String> survey, Prices prices) {
        CaveOre caves = CaveOre.parse(name, survey);
        EarlyRunModel.Zone fill = EarlyRunModel.Zone.load(name);
        List<Ware> rock = new ArrayList<>();
        double oreChance = 0;
        for (OreType type : OreType.values()) {
            double chance = type == OreType.CICATRIUM
                    ? fill.cicatriumChance()
                    : fill.chances().getOrDefault(type, 0.0);
            if (chance > 0) {
                rock.add(ware(type, chance, prices));
                oreChance += chance;
            }
        }
        List<Ware> walls = new ArrayList<>();
        List<Ware> finds = new ArrayList<>();
        long passed = Math.max(1, caves.total());
        caves.ores().forEach((type, count) -> walls.add(ware(type, count / (double) passed, prices)));
        // The survey counts ores only: a find is as common beside them on a wall as it is in the rock.
        for (FindKind kind : FindKind.values()) {
            double chance = EarlyRunModel.placedChance(name, kind.blockId().toString());
            if (chance > 0) {
                Ware find = new Ware(prices.of(kind.sale()), kind.mass(), null, kind.sale(), chance);
                rock.add(find);
                finds.add(find.times(1 / oreChance));
            }
        }
        walls.addAll(finds);
        double rows = (double) caves.rows();
        return new ZoneOre(
                name,
                Math.min(1, caves.bored() / rows),
                caves.total() / rows,
                caves.flown() / (double) passed,
                caves.danger().slabsTaking() / (double) passed,
                Danger.of(name, caves),
                List.copyOf(rock),
                List.copyOf(walls),
                List.copyOf(finds),
                EarlyRunModel.companyRockChance(name) > 0);
    }

    static Ware ware(OreType type, double share, Prices prices) {
        return new Ware(prices.of(type.sale()), type.mass(), type, type.sale(), share);
    }

    private static int layerOf(String zone) {
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            if (EarlyRunModel.zoneNames(layer).contains(zone)) {
                return layer;
            }
        }
        throw new IllegalArgumentException("no layer has a zone " + zone);
    }

    /** The chance that one roll of the drilling draws a limpet in {@code zone} (#921): the game's own, 0 where dry. */
    private static double chanceOfLimpet(String zone) {
        int index = EarlyRunModel.zoneNames(Dive.FLOODED).indexOf(zone);
        return index < 0 ? 0 : LimpetTuning.DEFAULT.chance(index);
    }

    /** The chance that one block of the rock is an ore or a find. */
    double chanceInRock() {
        return inRock.stream().mapToDouble(Ware::share).sum();
    }

    /** This zone where nothing hurts a pod. */
    ZoneOre withoutDanger() {
        return withDanger(Danger.NONE);
    }

    ZoneOre withDanger(Danger other) {
        return new ZoneOre(
                name, rockShare, wallPerRow, flownPerOre, slabsPerOre, other, inRock, onWalls, finds, companyRock);
    }

    /** This zone with no Goldium and no Platinium on its cave walls; what is in the rock stays. */
    ZoneOre withoutWallGold() {
        List<Ware> left = onWalls.stream()
                .filter(ware -> ware.ore() != OreType.GOLDIUM && ware.ore() != OreType.PLATINIUM)
                .toList();
        double kept = left.stream().mapToDouble(Ware::share).sum()
                / onWalls.stream().mapToDouble(Ware::share).sum();
        return new ZoneOre(
                name,
                rockShare,
                wallPerRow * kept,
                flownPerOre / kept,
                slabsPerOre,
                danger,
                inRock,
                left,
                finds,
                companyRock);
    }

    /** What a pilot who takes one in {@code seenPerTaken} of the walls' ores takes: the dearest, shares adding to 1. */
    List<Ware> picked(double seenPerTaken) {
        List<Ware> dearest = new ArrayList<>(onWalls);
        dearest.sort(Comparator.comparingDouble(Ware::value).reversed().thenComparingDouble(Ware::mass));
        double left = onWalls.stream().mapToDouble(Ware::share).sum() / seenPerTaken;
        double all = left;
        List<Ware> picked = new ArrayList<>();
        for (Ware ware : dearest) {
            double share = Math.min(left, ware.share());
            if (share > 0) {
                picked.add(ware.times(share / all / ware.share()));
                left -= share;
            }
        }
        return picked;
    }
}
