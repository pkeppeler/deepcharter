package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindClearance;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.outpost.OutpostRates;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Run;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Zone;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.balance.Dive;
import io.github.pkeppeler.deepcharter.test.support.balance.Dives;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the finds (#1659): their kinds and finds, their worth and weight, and how a scanner shows one.
 */
public class FindsTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(FindsTest.class);

    /**
     * What a find sells for, in dives of its layer, at least and at most (#1659). (A) Carried over from the bands in
     * runs (ADR 0222). Layer 3's band is layer 2's (#2267): its dives pay more with the parts' new effects, and a
     * fossil keeps its price, because a dearer one makes giving up a layer 3 wreck cost less than the 9 minutes of
     * digging that balance/limits.txt asks for.
     */
    private static final Map<Integer, List<Double>> DIVE_SHARES =
            Map.of(1, List.of(0.22, 0.35), 2, List.of(0.34, 0.53), 3, List.of(0.34, 0.53));

    /**
     * The bore whose scanner reach should hold one find, as {@code OrePlacementTest} counts it: a stock Mole in layer
     * 1 from the surface, a Mole with tier 2 parts in layer 2 from the outpost, a Prospector with tier 3 parts in
     * layer 3 from the outpost.
     */
    static Run runAt(int layer) {
        return switch (layer) {
            case 1 -> EarlyRunModel.run(Zone.load("topsoil_claims"), PodStats.base(), 0);
            case 2 -> EarlyRunModel.layerTwoRun(Zone.load("upper_levels"), EarlyRunModel.mole(2, 2, 2));
            case 3 -> EarlyRunModel.layerThreeRun(Zone.load("garden"), EarlyRunModel.mole(3, 3, 3));
            default -> throw new IllegalArgumentException("no find kind in layer " + layer);
        };
    }

    /** What the terminal where a dive of the find's layer ends pays: the colony's for layer 1, an outpost's below. */
    private static long priceWhereItsDiveEnds(FindKind kind) {
        return FindBlocks.layerOf(kind) == 1 ? OutpostRates.colonyFindPrice(kind) : OutpostRates.outpostFindPrice(kind);
    }

    @GameTest
    public void eachKindHasSixFindsAndItsBlockGivesOneOfThem(GameTestHelper helper) {
        RandomSource random = RandomSource.create(1659);
        for (FindKind kind : FindKind.values()) {
            int size = Find.of(kind).size();
            if (size != 6) {
                throw failure(helper, "%s has %d finds, the set is six", kind, size);
            }
            Set<Find> rolled = EnumSet.noneOf(Find.class);
            for (int i = 0; i < 600; i++) {
                ItemStack stack = FindRegistry.roll(kind, random);
                Find find = FindRegistry.findOf(stack).orElseThrow(() -> failure(helper, "%s is no find", stack));
                if (find.kind() != kind) {
                    throw failure(helper, "a %s block gave %s, a find of %s", kind, find, find.kind());
                }
                rolled.add(find);
            }
            if (!rolled.containsAll(Find.of(kind))) {
                throw failure(helper, "600 rolls of %s gave only %s", kind, rolled);
            }
        }
        helper.succeed();
    }

    /**
     * A find sells for its share of a dive at its layer (#1659), at the terminal where that dive ends: the colony for
     * layer 1's, an outpost at its share for layers 2 and 3, whose dives start and sell there. It weighs what the
     * dearest sale ore its layer places does (Cicatrium apart), so it costs that much hold space.
     */
    @GameTest
    public void aFindIsWorthItsShareOfADiveAtItsLayerAndWeighsItsDearestOre(GameTestHelper helper) {
        for (FindKind kind : FindKind.values()) {
            Dive dive = FindBlocks.layerOf(kind) == 1 ? Dives.first() : Dives.of(FindBlocks.layerOf(kind));
            List<Double> shares = Objects.requireNonNull(
                    DIVE_SHARES.get(FindBlocks.layerOf(kind)), () -> kind + "'s layer has no share");
            long price = priceWhereItsDiveEnds(kind);
            double share = price / dive.net();
            LOGGER.info(
                    "[economy] a {} find ${} where its dive ends: {} of a layer {} dive of {}",
                    kind,
                    price,
                    share,
                    FindBlocks.layerOf(kind),
                    dive);
            if (share < shares.getFirst() || share > shares.getLast()) {
                throw failure(
                        helper,
                        "a %s find sells for $%d where its dive ends, %.2f of a layer %d dive's $%.0f; %.2f to %.2f are"
                                + " allowed",
                        kind,
                        price,
                        share,
                        FindBlocks.layerOf(kind),
                        dive.net(),
                        shares.getFirst(),
                        shares.getLast());
            }
            OreType dearest = dearestOreOf(FindBlocks.layerOf(kind));
            if (Math.abs(kind.mass() - dearest.mass()) > 1e-4f) {
                throw failure(
                        helper,
                        "a %s find weighs %s, layer %d's dearest ore %s weighs %s",
                        kind,
                        kind.mass(),
                        FindBlocks.layerOf(kind),
                        dearest,
                        dearest.mass());
            }
            for (Find find : Find.of(kind)) {
                float mass = OreEncumbrance.massOf(FindRegistry.stack(find));
                if (Math.abs(mass - kind.mass()) > 1e-4f) {
                    throw failure(helper, "%s weighs %s in a pack, its kind %s", find, mass, kind.mass());
                }
            }
        }
        helper.succeed();
    }

    /**
     * The dearest sale ore any zone of {@code layer} places. Cicatrium is left out: it is the invented ore off the
     * ladder, light for its price (mass 2), so a find weighs what the ladder's top ore of its layer does.
     */
    private static OreType dearestOreOf(int layer) {
        OreType dearest = OreType.IRONIUM;
        for (String name : EarlyRunModel.zoneNames(layer)) {
            Zone zone = Zone.load(name);
            for (OreType ore : zone.chances().keySet()) {
                if (ore.value() > dearest.value()) {
                    dearest = ore;
                }
            }
        }
        return dearest;
    }

    /**
     * #1659: below the glint tier a find reads as the rock it sits in, drawn as that rock; the glint tier marks it
     * "something's here", still drawn as the rock; the kind tier shows it as the find it is.
     */
    @GameTest
    public void aScannerGlintsAtAFindFromTierTwoAndNamesItFromTierThree(GameTestHelper helper) {
        ScannerTuning tuning = ScannerTuning.DEFAULT;
        BlockPos origin = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos at = origin.relative(Direction.EAST, 2);
        BlockState rock = LayerBlocks.PACKED_SHALE.defaultBlockState();
        BlockState find = FindBlocks.of(FindKind.FOSSILS).in(rock);
        helper.getLevel().setBlock(at, find, 3);
        Map<Integer, Class<? extends Cell>> expected = Map.of(
                tuning.findGlintTier() - 1,
                Cell.Rock.class,
                tuning.findGlintTier(),
                Cell.FindGlint.class,
                tuning.findKindTier(),
                Cell.Find.class);
        for (Map.Entry<Integer, Class<? extends Cell>> entry : expected.entrySet()) {
            int tier = entry.getKey();
            ScanSlice slice = ScanSlice.scan(
                    helper.getLevel(), origin, Direction.EAST, tier, Chassis.MOLE, Set.of(), ScanSlice.FindReach.NONE);
            Cell cell = slice.cell(2, 0);
            if (!entry.getValue().isInstance(cell)) {
                throw failure(
                        helper, "a tier %d scanner reads a find as %s, expected %s", tier, cell, entry.getValue());
            }
            if (cell instanceof Cell.FindGlint glint && glint.cave()) {
                throw failure(helper, "a tier %d scanner glints at a find as a crate cave", tier);
            }
            BlockState drawn = slice.state(2, 0);
            boolean named = tier >= tuning.findKindTier();
            if (named ? drawn != find : !drawn.is(LayerBlocks.PACKED_SHALE)) {
                throw failure(
                        helper,
                        "a tier %d scanner draws the find as %s; it shows %s",
                        tier,
                        drawn,
                        named ? find : rock);
            }
        }
        // #1653: a deep crate glints too, but as a crate cave, so a tier 2 pilot can tell a cave from a find.
        BlockPos crate = origin.relative(Direction.EAST, 3);
        helper.getLevel().setBlock(crate, LayerBlocks.CAVE_CRATE.in(1, Direction.NORTH), 3);
        Cell glint = ScanSlice.scan(
                        helper.getLevel(),
                        origin,
                        Direction.EAST,
                        tuning.findGlintTier(),
                        Chassis.MOLE,
                        Set.of(),
                        ScanSlice.FindReach.NONE)
                .cell(3, 0);
        if (!(glint instanceof Cell.FindGlint found) || !found.cave()) {
            throw failure(
                    helper,
                    "a tier %d scanner reads a deep crate as %s, not a crate cave's glint",
                    tuning.findGlintTier(),
                    glint);
        }
        helper.succeed();
    }

    /** #1659: a hold holding a find beside ore keeps both through a save and a load of the pod. */
    @GameTest
    public void aHoldWithAFindSurvivesASaveAndALoad(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.GOLDIUM));
        pod.cargo().tryAddFind(pod, HoldReason.MINED, FindRegistry.stack(Find.FOSSIL_SKULL));
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        pod.saveWithoutId(output);
        PodEntity loaded = TestEntities.create(PodRegistry.POD, level);
        loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
        List<ItemStack> finds = loaded.cargo().finds();
        if (finds.size() != 1
                || FindRegistry.findOf(finds.getFirst()).orElse(null) != Find.FOSSIL_SKULL
                || loaded.cargo().count(OreType.GOLDIUM) != 1) {
            throw failure(
                    helper,
                    "a hold of one Goldium and a fossil skull loads as %s Goldium and finds %s",
                    loaded.cargo().count(OreType.GOLDIUM),
                    finds);
        }
        helper.succeed();
    }

    /**
     * #1659: a find in the wall of a hollow the game cuts (a claim shaft, an outpost's hall, the Conduit) goes back to
     * its rock; one further out than {@link FindClearance#BLOCKS} stays.
     */
    @GameTest
    public void aFindInAHollowsWallGoesBackToItsRock(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState rock = LayerBlocks.PACKED_SHALE.defaultBlockState();
        BlockState find = FindBlocks.of(FindKind.CLAIM_TOOLS).in(rock);
        BlockPos hollow = helper.absolutePos(new BlockPos(1, 1, 1));
        BlockPos wall = hollow.east(FindClearance.BLOCKS);
        BlockPos beyond = hollow.east(FindClearance.BLOCKS + 1);
        level.setBlock(wall, find, 3);
        level.setBlock(beyond, find, 3);
        FindClearance.clear(level, hollow, hollow);
        if (level.getBlockState(wall) != rock || level.getBlockState(beyond) != find) {
            throw failure(
                    helper,
                    "after the clearance the find %d blocks out is %s and the one %d out is %s",
                    FindClearance.BLOCKS,
                    level.getBlockState(wall),
                    FindClearance.BLOCKS + 1,
                    level.getBlockState(beyond));
        }
        helper.succeed();
    }
}
