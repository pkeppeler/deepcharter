package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.StructureKind;
import io.github.pkeppeler.deepcharter.layer.StructureSite;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTuning;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;

/**
 * Server GameTests for the wreck locator (#1676), in layer 1. Each test has its own X, at least 700 blocks from the
 * next, so no test's wrecks are in another's reach (tier 2 reaches 256). The locating Mole stands at ({@code x}, {@link
 * #FEET}, {@link #Z}); the wrecks lie at offsets from it. Wrecks are Moles at hull 0, which become wrecks as they enter
 * the world.
 */
public class WreckLocatorTest {
    private static final AtomicInteger OWNERS = new AtomicInteger();
    private static final int Z = -5200;
    private static final int FEET = TestLayers.worldY(1, 40);
    /** Ticks the locator gets to take its first reading through its own tick. */
    private static final int READ_TICKS = 60;

    private static MockPlayer owner(GameTestHelper helper) {
        MockPlayer owner = MockPlayers.join(helper, "Locator owner " + OWNERS.incrementAndGet());
        owner.player().setGameMode(GameType.SURVIVAL);
        return owner;
    }

    private static CharterId charterOf(GameTestHelper helper, MockPlayer player) {
        return Charters.charterOfOrThrow(
                        helper.getLevel().getServer(), player.player().getUUID())
                .orElseThrow()
                .id();
    }

    /**
     * A Mole at the site's middle with a locator of {@code tier} (0 for none), registered to {@code owner}'s charter.
     */
    private static PodEntity locating(GameTestHelper helper, ServerLevel level, int x, int tier, MockPlayer owner) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(x + 0.5, FEET, Z + 0.5);
        pod.setNoGravity(true);
        level.addFreshEntity(pod);
        // A pod is owned by its first part's charter: a scanner for the pod with no locator.
        ScannerPods.fit(
                helper.getLevel().getServer(),
                owner.player(),
                pod,
                tier == 0 ? ComponentTrack.SCANNER : ComponentTrack.LOCATOR,
                Math.max(1, tier));
        return pod;
    }

    /** A wrecked Mole at the offset from the site's middle, registered to {@code owner} (null for nobody's). */
    private static PodEntity wreck(ServerLevel level, int x, BlockPos offset, CharterId owner) {
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(x + offset.getX() + 0.5, FEET + offset.getY(), Z + offset.getZ() + 0.5);
        pod.setNoGravity(true);
        if (owner != null) {
            PodComponents.register(pod, owner);
        }
        pod.setHull(0f);
        level.addFreshEntity(pod);
        return pod;
    }

    /**
     * Loads the columns of the site and of every offset, then runs {@code body} with the level and a list to put pods
     * in, discards those pods and succeeds.
     */
    private static void site(
            GameTestHelper helper, int x, List<BlockPos> offsets, BiConsumer<ServerLevel, List<Entity>> body) {
        ServerLevel level = TestLayers.level(helper, 1);
        List<BlockPos> columns = new ArrayList<>();
        columns.add(new BlockPos(x, FEET, Z));
        offsets.forEach(offset -> columns.add(new BlockPos(x, FEET, Z).offset(offset)));
        FarChunks.awaitAllEntityTicking(helper, level, columns, () -> {
            List<Entity> made = new ArrayList<>();
            try {
                body.accept(level, made);
            } finally {
                made.forEach(Entity::discard);
            }
            helper.succeed();
        });
    }

    /** Blocks each step of {@link #clearOfWreckSites} moves the pod along x. */
    private static final int CLEAR_STEP = 64;

    /** Blocks past the locator's reach that {@link #clearOfWreckSites} keeps a site, for the pod's own offsets. */
    private static final int CLEAR_MARGIN = 8;

    /** Steps either way {@link #clearOfWreckSites} tries, all inside this class's claim. */
    private static final int CLEAR_STEPS = 6;

    /**
     * An x near {@code wanted} where a tier 2 locator at {@link #FEET} reaches no wreck site's Prospector. Every
     * spacing cell of Prospector's Run, in the same level 200-odd blocks below, holds one, drawn and sighted with the
     * column the test loads, and where each lands follows the world seed and the site's size (#1678 moved them).
     */
    private static int clearOfWreckSites(GameTestHelper helper, int wanted) {
        ServerLevel level = TestLayers.level(helper, StructureKind.WRECK.layer());
        LayerChain.Band band = TestLayers.band(level, StructureKind.WRECK.layer());
        BlockPos conduit = Colony.anchor(level.getServer(), ColonyAnchor.CONDUIT)
                .orElseThrow(() -> failure(helper, "the colony was not built"));
        int spacing = LayerTuning.DEFAULT.structureSpacing();
        int reach = WreckTuning.DEFAULT.locatorRanges().getLast() + CLEAR_MARGIN;
        for (int step = 0; step <= 2 * CLEAR_STEPS; step++) {
            int x = wanted + (step % 2 == 0 ? 1 : -1) * ((step + 1) / 2) * CLEAR_STEP;
            BlockPos pod = new BlockPos(x, FEET, Z);
            boolean clear = true;
            for (int cellX = Math.floorDiv(x - reach, spacing); cellX <= Math.floorDiv(x + reach, spacing); cellX++) {
                for (int cellZ = Math.floorDiv(Z - reach, spacing);
                        cellZ <= Math.floorDiv(Z + reach, spacing);
                        cellZ++) {
                    BlockPos origin = StructureSite.in(
                                    level.getSeed(),
                                    StructureKind.WRECK,
                                    band.minY(),
                                    band.height(),
                                    cellX,
                                    cellZ,
                                    conduit)
                            .origin();
                    clear &= origin.distSqr(pod) > (double) reach * reach;
                }
            }
            if (clear) {
                return x;
            }
        }
        throw failure(
                helper, "no x within %d blocks of %d is clear of every wreck site", CLEAR_STEPS * CLEAR_STEP, wanted);
    }

    private static void expectFound(GameTestHelper helper, WreckLocator.Reading reading, BlockPos offset) {
        if (!reading.found()
                || reading.dx() != offset.getX()
                || reading.dy() != offset.getY()
                || reading.dz() != offset.getZ()) {
            throw failure(helper, "the locator should point to the wreck at %s, it reads %s", offset, reading);
        }
    }

    // ---- what it reads: bearing and depth ----

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + READ_TICKS + 40)
    public void aWreckAtAKnownOffsetReadsItsBearingAndDepthThroughThePodsTick(GameTestHelper helper) {
        int x = 0;
        // 30 east, 40 north, 12 below: 50 m away across, bearing 37 degrees (NE), 12 m down.
        BlockPos offset = new BlockPos(30, -12, -40);
        MockPlayer owner = owner(helper);
        ServerLevel level = TestLayers.level(helper, 1);
        PodEntity[] pods = new PodEntity[2];
        FarChunks.awaitAllEntityTicking(
                helper, level, List.of(new BlockPos(x, FEET, Z), new BlockPos(x, FEET, Z).offset(offset)), () -> {
                    pods[0] = locating(helper, level, x, 1, owner);
                    pods[1] = wreck(level, x, offset, charterOf(helper, owner));
                });
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            if (pods[0] == null || ++ticks[0] < READ_TICKS) {
                return;
            }
            if (ticks[0] == READ_TICKS) {
                try {
                    if (!Wrecks.isWreck(pods[1])) {
                        throw failure(helper, "a Mole that enters the world at hull 0 is a wreck");
                    }
                    WreckLocator.Reading reading = WreckLocator.reading(pods[0])
                            .orElseThrow(() -> failure(helper, "a pod with a locator has a reading"));
                    expectFound(helper, reading, offset);
                    if (reading.metresAcross() != 50) {
                        throw failure(helper, "the wreck is 50 m away across, the locator reads %s", reading);
                    }
                    if (reading.bearingDegrees() != 37
                            || !reading.compassPoint().equals("NE")) {
                        throw failure(
                                helper,
                                "the wreck bears 37 degrees, NE, the locator reads %s degrees, %s",
                                reading.bearingDegrees(),
                                reading.compassPoint());
                    }
                    if (reading.metresDown() != 12) {
                        throw failure(helper, "the wreck is 12 m down, the locator reads %s", reading.metresDown());
                    }
                } finally {
                    pods[0].discard();
                    pods[1].discard();
                }
                helper.succeed();
            }
        });
    }

    @GameTest
    public void theBearingRunsClockwiseFromNorth(GameTestHelper helper) {
        record Case(int dx, int dz, int degrees, String point) {}
        List<Case> cases = List.of(
                new Case(0, -10, 0, "N"),
                new Case(10, 0, 90, "E"),
                new Case(0, 10, 180, "S"),
                new Case(-10, 0, 270, "W"),
                new Case(-10, -10, 315, "NW"),
                new Case(10, 10, 135, "SE"));
        for (Case c : cases) {
            WreckLocator.Reading reading = new WreckLocator.Reading(true, c.dx(), 3, c.dz());
            if (reading.bearingDegrees() != c.degrees()
                    || !reading.compassPoint().equals(c.point())) {
                throw failure(
                        helper,
                        "a wreck %s east and %s south bears %s (%s), the reading says %s (%s)",
                        c.dx(),
                        c.dz(),
                        c.degrees(),
                        c.point(),
                        reading.bearingDegrees(),
                        reading.compassPoint());
            }
            if (reading.metresUp() != 3 || reading.metresDown() != 0) {
                throw failure(helper, "a wreck 3 blocks up reads 3 m up and 0 down: %s", reading);
            }
        }
        helper.succeed();
    }

    // ---- tier 1 against tier 2: reach and ownership ----

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void tierOneFindsOnlyTheChartersOwnWrecksAndTierTwoFindsAny(GameTestHelper helper) {
        int x = 800;
        BlockPos foreignNear = new BlockPos(10, 0, 0);
        BlockPos ownFar = new BlockPos(-40, -5, 20);
        MockPlayer owner = owner(helper);
        MockPlayer stranger = owner(helper);
        site(helper, x, List.of(foreignNear, ownFar), (level, made) -> {
            PodEntity strangers = locating(helper, level, x + 3, 1, stranger);
            made.add(strangers);
            PodEntity tierOne = locating(helper, level, x, 1, owner);
            made.add(tierOne);
            made.add(wreck(level, x, foreignNear, charterOf(helper, stranger)));
            made.add(wreck(level, x, ownFar, charterOf(helper, owner)));
            expectFound(helper, WreckLocator.locate(level, tierOne), ownFar);
            ScannerPods.fit(helper.getLevel().getServer(), owner.player(), tierOne, ComponentTrack.LOCATOR, 2);
            expectFound(helper, WreckLocator.locate(level, tierOne), foreignNear);
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void tierOneReachesOneHundredAndTwentyEightBlocksAndTierTwoTwoHundredAndFiftySix(GameTestHelper helper) {
        int x = 1600;
        BlockPos pastOne = new BlockPos(140, 0, 0);
        BlockPos pastTwo = new BlockPos(0, 0, 262);
        MockPlayer owner = owner(helper);
        if (WreckTuning.DEFAULT.locatorRange(1) != 128 || WreckTuning.DEFAULT.locatorRange(2) != 256) {
            throw failure(helper, "tier 1 reaches 128 blocks and tier 2 256");
        }
        site(helper, x, List.of(pastOne, pastTwo), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            made.add(wreck(level, x, pastOne, charterOf(helper, owner)));
            made.add(wreck(level, x, pastTwo, charterOf(helper, owner)));
            WreckLocator.Reading one = WreckLocator.locate(level, pod);
            if (one.found()) {
                throw failure(helper, "tier 1 finds nothing 140 blocks off, it reads %s", one);
            }
            ScannerPods.fit(helper.getLevel().getServer(), owner.player(), pod, ComponentTrack.LOCATOR, 2);
            expectFound(helper, WreckLocator.locate(level, pod), pastOne);
        });
    }

    // ---- nothing in range, and what it never points to ----

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void withNothingInRangeTheReadingSaysSo(GameTestHelper helper) {
        int x = clearOfWreckSites(helper, 2400);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 2, owner);
            made.add(pod);
            WreckLocator.Reading reading = WreckLocator.locate(level, pod);
            if (reading.found() || !reading.equals(WreckLocator.Reading.NONE)) {
                throw failure(helper, "with no wreck in reach the locator reads none, it reads %s", reading);
            }
            if (WreckLocator.reach(pod) != 256) {
                throw failure(helper, "a tier 2 locator reaches 256 blocks, it reaches %s", WreckLocator.reach(pod));
            }
            PodEntity bare = locating(helper, level, x + 4, 0, owner);
            made.add(bare);
            if (WreckLocator.reading(bare).isPresent()) {
                throw failure(helper, "a pod with no locator has no reading");
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void theStoryProspectorIsLeftToTheNotes(GameTestHelper helper) {
        int x = 3200;
        BlockPos story = new BlockPos(20, -6, 0);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(story), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 2, owner);
            made.add(pod);
            PodEntity lore = TestEntities.create(PodRegistry.PROSPECTOR, level);
            lore.setPos(x + story.getX() + 0.5, FEET + story.getY(), Z + story.getZ() + 0.5);
            lore.setNoGravity(true);
            lore.setHull(0f);
            PodComponents.markFamousProspector(lore);
            level.addFreshEntity(lore);
            made.add(lore);
            WreckLocator.Reading reading = WreckLocator.locate(level, pod);
            if (reading.found()) {
                throw failure(helper, "the story Prospector is found by its Notes, not the locator: %s", reading);
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void aKnownWreckWhoseChunkIsNotLoadedIsStillFound(GameTestHelper helper) {
        int x = 4000;
        BlockPos offset = new BlockPos(-30, 4, -30);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(offset), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            PodEntity lost = wreck(level, x, offset, charterOf(helper, owner));
            // As its chunk unloading does: the entity leaves the level and is kept on disk.
            lost.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            if (level.getEntity(lost.getUUID()) != null) {
                throw failure(helper, "the unloaded wreck is out of the level");
            }
            expectFound(helper, WreckLocator.locate(level, pod), offset);
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void aWreckRemovedForGoodOrRestoredIsForgotten(GameTestHelper helper) {
        int x = 4800;
        BlockPos scrapped = new BlockPos(12, 0, 0);
        BlockPos restored = new BlockPos(0, 0, 16);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(scrapped, restored), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            wreck(level, x, scrapped, charterOf(helper, owner)).discard();
            PodEntity fixed = wreck(level, x, restored, charterOf(helper, owner));
            made.add(fixed);
            Wrecks.restore(fixed, 10f);
            WreckLocator.Reading reading = WreckLocator.locate(level, pod);
            if (reading.found()) {
                throw failure(helper, "a scrapped wreck and a restored pod are not wrecks to find: %s", reading);
            }
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)
    public void aWreckOnThePodsOwnCableIsNotTheOneItPointsTo(GameTestHelper helper) {
        int x = -800;
        BlockPos towed = new BlockPos(3, 0, 0);
        BlockPos farther = new BlockPos(0, -8, 30);
        MockPlayer owner = owner(helper);
        site(helper, x, List.of(towed, farther), (level, made) -> {
            PodEntity pod = locating(helper, level, x, 1, owner);
            made.add(pod);
            PodEntity onCable = wreck(level, x, towed, charterOf(helper, owner));
            made.add(onCable);
            made.add(wreck(level, x, farther, charterOf(helper, owner)));
            expectFound(helper, WreckLocator.locate(level, pod), towed);
            PodTowing.attach(pod, onCable);
            expectFound(helper, WreckLocator.locate(level, pod), farther);
        });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + READ_TICKS + 40)
    public void aPodWithNoPowerSaysSoAndNotThatNothingIsInReach(GameTestHelper helper) {
        int x = -1200;
        BlockPos offset = new BlockPos(10, 0, 10);
        MockPlayer owner = owner(helper);
        ServerLevel level = TestLayers.level(helper, 1);
        PodEntity[] pods = new PodEntity[2];
        FarChunks.awaitAllEntityTicking(
                helper, level, List.of(new BlockPos(x, FEET, Z), new BlockPos(x, FEET, Z).offset(offset)), () -> {
                    pods[0] = locating(helper, level, x, 1, owner);
                    pods[1] = wreck(level, x, offset, charterOf(helper, owner));
                    pods[0].setStranded(true);
                });
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            if (pods[0] == null || ++ticks[0] < READ_TICKS) {
                return;
            }
            if (ticks[0] == READ_TICKS) {
                try {
                    WreckLocator.Reading reading = WreckLocator.reading(pods[0])
                            .orElseThrow(() -> failure(helper, "a pod with a locator has a reading"));
                    if (!reading.equals(WreckLocator.Reading.NO_POWER)) {
                        throw failure(helper, "a stranded pod's locator reads no power, it reads %s", reading);
                    }
                } finally {
                    pods[0].discard();
                    pods[1].discard();
                }
                helper.succeed();
            }
        });
    }

    /** #1700: a wreck that comes into reach pings once for a rider, by the locator's own event and not the sonar's. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + READ_TICKS + 40)
    public void aWreckThatComesIntoReachPingsOnceForTheRider(GameTestHelper helper) {
        int x = 4400;
        BlockPos offset = new BlockPos(20, 0, 0);
        MockPlayer owner = owner(helper);
        ServerLevel level = TestLayers.level(helper, 1);
        FarChunks.awaitAllEntityTicking(
                helper, level, List.of(new BlockPos(x, FEET, Z), new BlockPos(x, FEET, Z).offset(offset)), () -> {
                    PodEntity pod = locating(helper, level, x, 1, owner);
                    // Only now: on foot in the rock while the chunks loaded, the owner would suffocate.
                    owner.teleportTo(level, pod.position(), 0f, 0f);
                    if (!owner.player().startRiding(pod)) {
                        throw failure(helper, "the owner should board the pod");
                    }
                    PodEntity lost = wreck(level, x, offset, charterOf(helper, owner));
                    helper.runAfterDelay(READ_TICKS, () -> {
                        List<String> pings = owner.soundsHeardAtPlaces().stream()
                                .filter(sound -> sound.at().closerThan(pod.position(), 2))
                                .map(sound -> sound.id().getPath())
                                .filter(path -> path.startsWith("scanner."))
                                .toList();
                        owner.leave();
                        pod.discard();
                        lost.discard();
                        if (!pings.equals(List.of("scanner.locator"))) {
                            throw failure(helper, "a wreck in reach should ping as the locator once, heard %s", pings);
                        }
                        helper.succeed();
                    });
                });
    }

    @GameTest
    public void theTiersHaveTheirPrices(GameTestHelper helper) {
        long one = UpgradeTuning.DEFAULT.price(ComponentTrack.LOCATOR, 1);
        long two = UpgradeTuning.DEFAULT.price(ComponentTrack.LOCATOR, 2);
        if (one != 400 || two != 1500 || ComponentTrack.LOCATOR.maxTier() != 2) {
            throw failure(
                    helper,
                    "the locator's tier 1 costs $400 and tier 2 costs $1,500 over 2 tiers, it costs $%s and $%s over %s",
                    one,
                    two,
                    ComponentTrack.LOCATOR.maxTier());
        }
        helper.succeed();
    }
}
