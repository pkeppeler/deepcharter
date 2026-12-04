package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.Find;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice.Cell;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Run;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel.Zone;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the finds (#1659): their kinds and finds, their worth and weight, and how a scanner shows one.
 */
public class FindsTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(FindsTest.class);

    /** A find sells for between these shares of one run's net income at its layer: "about one run" (#1659). */
    private static final double RUN_SHARE_MIN = 0.8;

    private static final double RUN_SHARE_MAX = 1.25;

    /**
     * The run that prices each layer's find, as the economy bands use them: a stock Mole in layer 1 from the surface, a
     * Mole with tier 2 parts in layer 2 from the outpost, a Prospector with tier 3 parts in layer 3 from the outpost.
     */
    static Run runAt(int layer) {
        return switch (layer) {
            case 1 -> EarlyRunModel.run(Zone.load("topsoil_claims"), PodStats.base(), 0);
            case 2 -> EarlyRunModel.layerTwoRun(Zone.load("upper_levels"), EarlyRunModel.mole(2, 2, 2));
            case 3 ->
                EarlyRunModel.layerThreeRun(Chassis.PROSPECTOR, Zone.load("garden"), EarlyRunModel.mole(3, 3, 3), 0f);
            default -> throw new IllegalArgumentException("no find kind in layer " + layer);
        };
    }

    @GameTest
    public void eachKindHasSixFindsAndItsBlockGivesOneOfThem(GameTestHelper helper) {
        RandomSource random = RandomSource.create(1659);
        for (FindKind kind : FindKind.values()) {
            if (Find.of(kind).size() != 6) {
                throw failure(
                        helper,
                        "%s has %d finds, the set is six",
                        kind,
                        Find.of(kind).size());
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
     * A find sells for about one run's net at its layer (#1659), so a detour to one pays like an extra run, and weighs
     * what the dearest sale ore its layer places does (Cicatrium apart), so it costs that much hold space.
     */
    @GameTest
    public void aFindIsWorthAboutOneRunAtItsLayerAndWeighsItsDearestOre(GameTestHelper helper) {
        for (FindKind kind : FindKind.values()) {
            Run run = runAt(kind.layer());
            double share = kind.value() / run.net();
            LOGGER.info(
                    "[economy] a {} find ${}: {} of a layer {} run of {}",
                    kind,
                    kind.value(),
                    share,
                    kind.layer(),
                    run);
            if (share < RUN_SHARE_MIN || share > RUN_SHARE_MAX) {
                throw failure(
                        helper,
                        "a %s find sells for $%d, %.2f of a layer %d run's $%.0f; %.2f to %.2f is about one run",
                        kind,
                        kind.value(),
                        share,
                        kind.layer(),
                        run.net(),
                        RUN_SHARE_MIN,
                        RUN_SHARE_MAX);
            }
            OreType dearest = dearestOreOf(kind.layer());
            if (Math.abs(kind.mass() - dearest.mass()) > 1e-4f) {
                throw failure(
                        helper,
                        "a %s find weighs %s, layer %d's dearest ore %s weighs %s",
                        kind,
                        kind.mass(),
                        kind.layer(),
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
        BlockState find = FindRegistry.block(FindKind.FOSSILS).in(rock);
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
            ScanSlice slice = ScanSlice.scan(helper.getLevel(), origin, Direction.EAST, tier, Chassis.MOLE);
            Cell cell = slice.cell(2, 0);
            if (!entry.getValue().isInstance(cell)) {
                throw failure(
                        helper, "a tier %d scanner reads a find as %s, expected %s", tier, cell, entry.getValue());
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
        helper.succeed();
    }
}
