package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

/**
 * Server GameTests for #400: the {@link ChassisChecks} of #399 run on every chassis the game ships, from the Mole
 * (1.9 wide, 2.9 tall: a 2-wide, 3-tall bore) to the Hauler (3.9 by 3.9: a 4 by 4 bore), so a change to either size
 * is checked against every behaviour that reads it. The first test pins the sizes and the ladder between them.
 */
public class ShippedChassisTest {
    private static final ChassisChecks MOLE = new ChassisChecks(Chassis.MOLE, PodRegistry.typeOf(Chassis.MOLE), 2000);
    private static final ChassisChecks PROSPECTOR =
            new ChassisChecks(Chassis.PROSPECTOR, PodRegistry.typeOf(Chassis.PROSPECTOR), 3000);
    private static final ChassisChecks BADGER =
            new ChassisChecks(Chassis.BADGER, PodRegistry.typeOf(Chassis.BADGER), 4000);
    private static final ChassisChecks HAULER =
            new ChassisChecks(Chassis.HAULER, PodRegistry.typeOf(Chassis.HAULER), 5000);

    /** Blocks across and high of the colony's doors: no pod is bigger until the town grows (ADR 0043). */
    private static final int COLONY_DOOR = 4;

    /**
     * The sizes are literals, so a change to one is a change to this test and to the table in mechanics.md. The ladder (ADR 0043): each
     * chassis of {@link Chassis#all()} is wider than the one before it, and so has more cells in a slab and in the
     * bore a sideways step cuts; at the width of the colony's doors it is taller instead (#2550). The Crawler is as
     * wide as the Hauler before it, and a row lower: it is bigger by what it bears and not by its box (#713).
     */
    @GameTest
    public void eachChassisHasItsSizeOnTheLadder(GameTestHelper helper) {
        if (Chassis.MOLE.width() != 1.9f || Chassis.MOLE.height() != 2.9f) {
            throw failure(helper, "the Mole is %s x %s, not 1.9 x 2.9", Chassis.MOLE.width(), Chassis.MOLE.height());
        }
        if (Chassis.PROSPECTOR.width() != 2.9f || Chassis.PROSPECTOR.height() != 2.9f) {
            throw failure(
                    helper,
                    "the Prospector is %s x %s, not 2.9 x 2.9",
                    Chassis.PROSPECTOR.width(),
                    Chassis.PROSPECTOR.height());
        }
        if (Chassis.BADGER.width() != 3.9f || Chassis.BADGER.height() != 2.9f) {
            throw failure(
                    helper, "the Badger is %s x %s, not 3.9 x 2.9", Chassis.BADGER.width(), Chassis.BADGER.height());
        }
        if (Chassis.BADGER.boreWidth() != 4 || Chassis.BADGER.boreHeight() != 3) {
            throw failure(
                    helper,
                    "the Badger's bore should be 4 x 3, it is %s x %s",
                    Chassis.BADGER.boreWidth(),
                    Chassis.BADGER.boreHeight());
        }
        if (Chassis.HAULER.width() != 3.9f || Chassis.HAULER.height() != 3.9f) {
            throw failure(
                    helper, "the Hauler is %s x %s, not 3.9 x 3.9", Chassis.HAULER.width(), Chassis.HAULER.height());
        }
        if (Chassis.MOLE.boreWidth() != 2
                || Chassis.MOLE.boreHeight() != 3
                || Chassis.PROSPECTOR.boreWidth() != 3
                || Chassis.PROSPECTOR.boreHeight() != 3) {
            throw failure(
                    helper,
                    "the bores should be 2 x 3 and 3 x 3, they are %s x %s and %s x %s",
                    Chassis.MOLE.boreWidth(),
                    Chassis.MOLE.boreHeight(),
                    Chassis.PROSPECTOR.boreWidth(),
                    Chassis.PROSPECTOR.boreHeight());
        }
        if (Chassis.CRAWLER.width() != Chassis.HAULER.width() || Chassis.CRAWLER.height() != Chassis.BADGER.height()) {
            throw failure(
                    helper, "the Crawler is %s x %s, not 3.9 x 2.9", Chassis.CRAWLER.width(), Chassis.CRAWLER.height());
        }
        Chassis smaller = null;
        for (Chassis chassis : Chassis.all()) {
            if (smaller != null && !chassis.equals(Chassis.CRAWLER)) {
                // Wider, until the colony's 4 x 4 doors: from there it grows a row taller (#2550).
                boolean atTheDoors = smaller.boreWidth() == COLONY_DOOR;
                if ((atTheDoors
                                ? chassis.boreWidth() != COLONY_DOOR || chassis.boreHeight() <= smaller.boreHeight()
                                : chassis.boreWidth() <= smaller.boreWidth())
                        || chassis.boreHeight() > COLONY_DOOR
                        || chassis.height() < smaller.height()
                        || chassis.boreWidth() * chassis.boreWidth() * chassis.boreHeight()
                                <= smaller.boreWidth() * smaller.boreWidth() * smaller.boreHeight()) {
                    throw failure(
                            helper,
                            "the %s should be bigger than the %s in width, or in height at the doors' width, and no lower",
                            chassis.id(),
                            smaller.id());
                }
            }
            smaller = chassis;
        }
        helper.succeed();
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aMoleBoresDownTheWholeOfItsFootprintAndNothingMore(GameTestHelper helper) {
        MOLE.boresDownTheWholeFootprintAndNothingMore(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aMoleBoresSidewaysTheWholeOfItsHeightAndWidth(GameTestHelper helper) {
        MOLE.boresSidewaysTheWholeHeightAndWidth(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS + 1500)
    public void aMoleLinesTheRingOfItsWholeFootprintAndBoxHeight(GameTestHelper helper) {
        MOLE.linesTheRingOfTheWholeFootprintAndBoxHeight(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aMoleSounderHearsAPocketInTheFarCornerOfItsFootprint(GameTestHelper helper) {
        MOLE.soundsAPocketInTheFarCornerOfTheFootprint(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aMoleSounderMarksTheSideOfAPocketAtTheTopOfItsBox(GameTestHelper helper) {
        MOLE.soundsTheSideOfAPocketAtTheTopOfTheBox(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aMoleThermalScannerMarksLavaAMarginBeyondItsWholeBore(GameTestHelper helper) {
        MOLE.scansLavaAMarginBeyondTheWholeBore(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aMoleLandsHardBySinkSpeedAndTheHullTakesIt(GameTestHelper helper) {
        MOLE.landsHardBySinkSpeedAndTheHullTakesIt(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aMoleTowedByAnotherTrailsWithoutTheTwoHullsOverlapping(GameTestHelper helper) {
        MOLE.trailsTowedWithoutTheTwoHullsOverlapping(helper);
    }

    @GameTest
    public void aMoleBoreHoldsOreInProportionToTheCellsOfItsSlab(GameTestHelper helper) {
        MOLE.holdsOreInProportionToTheCellsOfASlab(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aMoleWreckKeepsItsBoxAndTheBayParksClearOfIt(GameTestHelper helper) {
        MOLE.wreckKeepsItsBoxAndTheBayParksClearOfIt(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aMoleBayParksInPlacesThatFitAndNeverOverlap(GameTestHelper helper) {
        MOLE.parksInBayPlacesThatFitAndNeverOverlap(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aProspectorBoresDownTheWholeOfItsFootprintAndNothingMore(GameTestHelper helper) {
        PROSPECTOR.boresDownTheWholeFootprintAndNothingMore(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aProspectorBoresSidewaysTheWholeOfItsHeightAndWidth(GameTestHelper helper) {
        PROSPECTOR.boresSidewaysTheWholeHeightAndWidth(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS + 1500)
    public void aProspectorLinesTheRingOfItsWholeFootprintAndBoxHeight(GameTestHelper helper) {
        PROSPECTOR.linesTheRingOfTheWholeFootprintAndBoxHeight(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aProspectorSounderHearsAPocketInTheFarCornerOfItsFootprint(GameTestHelper helper) {
        PROSPECTOR.soundsAPocketInTheFarCornerOfTheFootprint(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aProspectorSounderMarksTheSideOfAPocketAtTheTopOfItsBox(GameTestHelper helper) {
        PROSPECTOR.soundsTheSideOfAPocketAtTheTopOfTheBox(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aProspectorThermalScannerMarksLavaAMarginBeyondItsWholeBore(GameTestHelper helper) {
        PROSPECTOR.scansLavaAMarginBeyondTheWholeBore(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aProspectorLandsHardBySinkSpeedAndTheHullTakesIt(GameTestHelper helper) {
        PROSPECTOR.landsHardBySinkSpeedAndTheHullTakesIt(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aProspectorTowedByAnotherTrailsWithoutTheTwoHullsOverlapping(GameTestHelper helper) {
        PROSPECTOR.trailsTowedWithoutTheTwoHullsOverlapping(helper);
    }

    @GameTest
    public void aProspectorBoreHoldsOreInProportionToTheCellsOfItsSlab(GameTestHelper helper) {
        PROSPECTOR.holdsOreInProportionToTheCellsOfASlab(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aProspectorWreckKeepsItsBoxAndTheBayParksClearOfIt(GameTestHelper helper) {
        PROSPECTOR.wreckKeepsItsBoxAndTheBayParksClearOfIt(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aProspectorBayParksInPlacesThatFitAndNeverOverlap(GameTestHelper helper) {
        PROSPECTOR.parksInBayPlacesThatFitAndNeverOverlap(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aBadgerBoresDownTheWholeOfItsFootprintAndNothingMore(GameTestHelper helper) {
        BADGER.boresDownTheWholeFootprintAndNothingMore(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aBadgerBoresSidewaysTheWholeOfItsHeightAndWidth(GameTestHelper helper) {
        BADGER.boresSidewaysTheWholeHeightAndWidth(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS + 1500)
    public void aBadgerLinesTheRingOfItsWholeFootprintAndBoxHeight(GameTestHelper helper) {
        BADGER.linesTheRingOfTheWholeFootprintAndBoxHeight(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aBadgerSounderHearsAPocketInTheFarCornerOfItsFootprint(GameTestHelper helper) {
        BADGER.soundsAPocketInTheFarCornerOfTheFootprint(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aBadgerSounderMarksTheSideOfAPocketAtTheTopOfItsBox(GameTestHelper helper) {
        BADGER.soundsTheSideOfAPocketAtTheTopOfTheBox(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aBadgerThermalScannerMarksLavaAMarginBeyondItsWholeBore(GameTestHelper helper) {
        BADGER.scansLavaAMarginBeyondTheWholeBore(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aBadgerLandsHardBySinkSpeedAndTheHullTakesIt(GameTestHelper helper) {
        BADGER.landsHardBySinkSpeedAndTheHullTakesIt(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aBadgerTowedByAnotherTrailsWithoutTheTwoHullsOverlapping(GameTestHelper helper) {
        BADGER.trailsTowedWithoutTheTwoHullsOverlapping(helper);
    }

    @GameTest
    public void aBadgerBoreHoldsOreInProportionToTheCellsOfItsSlab(GameTestHelper helper) {
        BADGER.holdsOreInProportionToTheCellsOfASlab(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aBadgerWreckKeepsItsBoxAndTheBayParksClearOfIt(GameTestHelper helper) {
        BADGER.wreckKeepsItsBoxAndTheBayParksClearOfIt(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aBadgerBayParksInPlacesThatFitAndNeverOverlap(GameTestHelper helper) {
        BADGER.parksInBayPlacesThatFitAndNeverOverlap(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aHaulerBoresDownTheWholeOfItsFootprintAndNothingMore(GameTestHelper helper) {
        HAULER.boresDownTheWholeFootprintAndNothingMore(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aHaulerBoresSidewaysTheWholeOfItsHeightAndWidth(GameTestHelper helper) {
        HAULER.boresSidewaysTheWholeHeightAndWidth(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS + 1500)
    public void aHaulerLinesTheRingOfItsWholeFootprintAndBoxHeight(GameTestHelper helper) {
        HAULER.linesTheRingOfTheWholeFootprintAndBoxHeight(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aHaulerSounderHearsAPocketInTheFarCornerOfItsFootprint(GameTestHelper helper) {
        HAULER.soundsAPocketInTheFarCornerOfTheFootprint(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aHaulerSounderMarksTheSideOfAPocketAtTheTopOfItsBox(GameTestHelper helper) {
        HAULER.soundsTheSideOfAPocketAtTheTopOfTheBox(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aHaulerThermalScannerMarksLavaAMarginBeyondItsWholeBore(GameTestHelper helper) {
        HAULER.scansLavaAMarginBeyondTheWholeBore(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aHaulerLandsHardBySinkSpeedAndTheHullTakesIt(GameTestHelper helper) {
        HAULER.landsHardBySinkSpeedAndTheHullTakesIt(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aHaulerTowedByAnotherTrailsWithoutTheTwoHullsOverlapping(GameTestHelper helper) {
        HAULER.trailsTowedWithoutTheTwoHullsOverlapping(helper);
    }

    @GameTest
    public void aHaulerBoreHoldsOreInProportionToTheCellsOfItsSlab(GameTestHelper helper) {
        HAULER.holdsOreInProportionToTheCellsOfASlab(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aHaulerWreckKeepsItsBoxAndTheBayParksClearOfIt(GameTestHelper helper) {
        HAULER.wreckKeepsItsBoxAndTheBayParksClearOfIt(helper);
    }

    @GameTest(maxTicks = ChassisChecks.TICKS)
    public void aHaulerBayParksInPlacesThatFitAndNeverOverlap(GameTestHelper helper) {
        HAULER.parksInBayPlacesThatFitAndNeverOverlap(helper);
    }
}
