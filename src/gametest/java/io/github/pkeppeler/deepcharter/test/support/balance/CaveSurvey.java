package io.github.pkeppeler.deepcharter.test.support.balance;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * Pilots sent down through real terrain ({@link CaveWalk}) in every zone of every built layer, and what they met as the
 * lines of {@code balance/cave-ore.txt}. The terrain comes from a fixed seed and every sum is of whole numbers, so two
 * machines write the same lines.
 */
public final class CaveSurvey {
    /** Places far apart, each the start of a world of its own as far as a cave can tell. */
    public static final int PATCHES = 5;
    /** The first patch's first chunk on both axes, and the chunks from one patch to the next along x. */
    public static final int FIRST_CHUNK = 2800;

    public static final int PATCH_STEP = 40;
    /** Chunks along a side of a patch. */
    public static final int PATCH_CHUNKS = 4;

    private static final int SIDE = PATCH_CHUNKS * 16;
    /** Blocks between two pilots' columns, and from the patch's side to the first: room to fly before the edge. */
    private static final int COLUMN_STEP = 8;

    private static final int COLUMN_MARGIN = 16;

    private final ServerLevel level;
    private final int minY = CampaignBands.layer(CampaignBands.lastLayer()).minY();
    private final int height = CampaignBands.layer(1).topExclusive() - minY;
    private final byte[][] patches = new byte[PATCHES][SIDE * SIDE * height];
    private final IdentityHashMap<BlockState, Byte> kinds = new IdentityHashMap<>();
    private final Map<String, CaveWalk.Tally> tallies = new LinkedHashMap<>();

    public CaveSurvey(ServerLevel level) {
        this.level = level;
    }

    public List<FarChunks.At> chunks() {
        List<FarChunks.At> chunks = new ArrayList<>();
        for (int patch = 0; patch < PATCHES; patch++) {
            int first = FIRST_CHUNK + patch * PATCH_STEP;
            chunks.addAll(FarChunks.rect(
                    level, first, FIRST_CHUNK, first + PATCH_CHUNKS - 1, FIRST_CHUNK + PATCH_CHUNKS - 1));
        }
        return chunks;
    }

    /** Copies one loaded chunk into its patch. */
    public void read(FarChunks.At at) {
        int patch = (at.chunkX() - FIRST_CHUNK) / PATCH_STEP;
        int x0 = (at.chunkX() - FIRST_CHUNK - patch * PATCH_STEP) * 16;
        int z0 = (at.chunkZ() - FIRST_CHUNK) * 16;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state =
                            level.getBlockState(pos.set((at.chunkX() << 4) + x, minY + y, (at.chunkZ() << 4) + z));
                    patches[patch][(y * SIDE + z0 + z) * SIDE + x0 + x] =
                            kinds.computeIfAbsent(state, CaveSurvey::kind);
                }
            }
        }
    }

    private static byte kind(BlockState state) {
        Optional<OreType> ore = OreRegistry.typeOf(state.getBlock());
        if (ore.isPresent()) {
            return (byte) (CaveWalk.ORE + ore.get().ordinal());
        }
        if (state.is(HazardBlocks.GAS_POCKET)) {
            return CaveWalk.GAS;
        }
        FluidState fluid = state.getFluidState();
        if (fluid.is(FluidTags.LAVA)) {
            return CaveWalk.LAVA;
        }
        if (!state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty()) {
            return CaveWalk.ROCK;
        }
        return fluid.is(FluidTags.WATER) ? CaveWalk.WATER : CaveWalk.OPEN;
    }

    /** The chassis a crew works a layer in: the smallest that SPEC section 7 builds for it. */
    public static Chassis podOf(int layer) {
        return switch (layer) {
            case 1, 2 -> Chassis.MOLE;
            case 3 -> Chassis.PROSPECTOR;
            default -> Chassis.BADGER;
        };
    }

    /** The walks there are, one a patch of a layer: few enough seconds each that the server ticks between two. */
    public int walks() {
        return PATCHES * CampaignBands.lastLayer();
    }

    /** Walks one patch of one layer. Call once every chunk is read, for each of {@link #walks}. */
    public void walk(int number) {
        int layer = number / PATCHES + 1;
        CampaignBands.Band band = CampaignBands.layer(layer);
        List<String> names = EarlyRunModel.zoneNames(layer);
        CaveWalk walk = new CaveWalk(
                patches[number % PATCHES], SIDE, height, podOf(layer).boreWidth());
        for (int zone = 0; zone < names.size(); zone++) {
            CaveWalk.Tally tally = tallies.computeIfAbsent(names.get(zone), name -> new CaveWalk.Tally());
            int top = -1;
            int bottom = height;
            for (int y = band.minY() + CampaignBands.crustRows(); y <= band.maxY(); y++) {
                if (Zones.index(names.size(), band.minY(), band.height(), y) == zone) {
                    top = Math.max(top, y - minY);
                    bottom = Math.min(bottom, y - minY);
                }
            }
            walk.enter(top, bottom);
            for (int x = COLUMN_MARGIN; x < SIDE - COLUMN_MARGIN; x += COLUMN_STEP) {
                for (int z = COLUMN_MARGIN; z < SIDE - COLUMN_MARGIN; z += COLUMN_STEP) {
                    walk.descend(x, z, top, bottom, tally);
                }
            }
        }
    }

    /**
     * How far luck with gold seams spreads one player's Mole, over {@code charters} seeded charters that draw their
     * caves from the ones flown here: a sentence for each fact. It is the one thing the averages cannot show, and needs
     * the caves themselves, so it is told here and not in the snapshot.
     */
    public List<String> luck(int charters) {
        Map<String, List<CaveWalk.Cave>> caves = new HashMap<>();
        for (String zone : EarlyRunModel.zoneNames(1)) {
            caves.put(zone, cavesOf(zone));
        }
        String top = EarlyRunModel.zoneNames(1).getFirst();
        List<CaveWalk.Cave> first = Objects.requireNonNull(caves.get(top));
        List<String> facts = new ArrayList<>();
        for (int sight : new int[] {16, 64, CaveWalk.ENOUGH}) {
            facts.add("luck: of %d caves of %s, %d show Goldium among their first %d ores and %d a seam of it"
                    .formatted(
                            first.size(),
                            top,
                            first.stream()
                                    .filter(cave -> cave.goldAt >= 0 && cave.goldAt < sight)
                                    .count(),
                            sight,
                            first.stream()
                                    .filter(cave -> cave.goldSeamAt >= 0 && cave.goldSeamAt < sight)
                                    .count()));
        }
        for (int seen : new int[] {2, 8}) {
            for (double prices : new double[] {1, 4}) {
                facts.add(luck(charters, caves, seen, prices));
            }
        }
        return facts;
    }

    private static String luck(int charters, Map<String, List<CaveWalk.Cave>> caves, int seen, double prices) {
        Assumption.Pilot pilot =
                Assumption.Pilot.TYPICAL.with(Assumption.SEEN_PER_TAKEN, seen / Assumption.SEEN_PER_TAKEN.value());
        List<Double> minutes = new ArrayList<>();
        List<Double> hauls = new ArrayList<>();
        List<Integer> baskets = new ArrayList<>();
        for (int seed = 0; seed < charters; seed++) {
            ProgressionModel.Climb climb = ProgressionModel.climb(
                    1,
                    pilot,
                    ProgressionModel.Shopper.EVERYTHING,
                    ProgressionModel.WhatIf.AS_IT_IS
                            .withLayerOnePricesTimes(prices)
                            .withLayers(1)
                            .withLuck(new Luck(caves, seen, seed)));
            minutes.add(climb.moleFinished(0));
            climb.dives().forEach(dive -> hauls.add(dive.dive().gross()));
            baskets.add(climb.dives().stream()
                    .mapToInt(dive -> dive.bought().size())
                    .max()
                    .orElseThrow());
        }
        Collections.sort(minutes);
        Collections.sort(hauls);
        Collections.sort(baskets);
        return ("luck: one ore in %d taken, layer 1 parts at %.0f times their price, %d charters: Mole at %.0f, %.0f, %.0f"
                        + " min (10th, 50th, 90th of 100); a haul $%.0f, $%.0f, $%.0f, the best $%.0f; most bought at one"
                        + " stop %d, %d, %d")
                .formatted(
                        seen,
                        prices,
                        charters,
                        at(minutes, 10),
                        at(minutes, 50),
                        at(minutes, 90),
                        at(hauls, 10),
                        at(hauls, 50),
                        at(hauls, 90),
                        hauls.getLast(),
                        at(baskets, 10),
                        at(baskets, 50),
                        at(baskets, 90));
    }

    private static <T> T at(List<T> sorted, int percent) {
        return sorted.get((sorted.size() - 1) * percent / 100);
    }

    /**
     * The most that one Mole with the best main parts brings out of one cave of layer 1: its hold full of the dearest
     * ores there, however far apart.
     */
    public long richestHold() {
        return EarlyRunModel.zoneNames(1).stream()
                .flatMap(zone -> cavesOf(zone).stream())
                .mapToLong(cave -> cave.ores.stream()
                        .mapToLong(ore -> OreType.values()[ore].value())
                        .boxed()
                        .sorted(Collections.reverseOrder())
                        .limit(Dives.bestPod(1).stats().cargoSlots())
                        .mapToLong(Long::longValue)
                        .sum())
                .max()
                .orElseThrow();
    }

    /** What a Mole's main parts cost, bought one after another to the best it takes. */
    public static double mainPartsOfAMole() {
        return Stakes.mainParts(Dives.bestPod(1), Prices.AS_THEY_ARE);
    }

    /** The share of the top zone's caves that show Silverium or better among the first {@code ores} on their walls. */
    public double topCavesThatShine(int ores) {
        List<CaveWalk.Cave> top = cavesOf(EarlyRunModel.zoneNames(1).getFirst());
        return top.stream()
                        .filter(cave -> cave.ores.stream()
                                .limit(ores)
                                .anyMatch(ore -> OreType.values()[ore].value() >= OreType.SILVERIUM.value()))
                        .count()
                / (double) top.size();
    }

    private List<CaveWalk.Cave> cavesOf(String zone) {
        return Objects.requireNonNull(tallies.get(zone), () -> "no pilot walked " + zone).caves;
    }

    /** What the pilots met, zone by zone from the top. Call once every walk is done. */
    public List<String> lines() {
        List<String> lines = new ArrayList<>();
        tallies.forEach((zone, tally) -> lines.addAll(CaveOre.lines(zone, tally)));
        return lines;
    }
}
