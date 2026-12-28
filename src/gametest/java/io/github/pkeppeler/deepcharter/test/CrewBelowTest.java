package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

/**
 * Server GameTests for the rule that nothing that works by itself closes the way up of a crew below (#2743): the
 * liner and the coolant beside, under and past a second pod, and the lines that tell the upper pilot. In layer 1. Each
 * test has its own X, far enough from the next that no crew of one is within another's reach. The upper pod is a Mole
 * at {@code x}, so its columns are {@code x - 1} and {@code x} and it rests on the column at {@code x} where a shaft
 * opens under the other.
 */
public class CrewBelowTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();

    private static final int Z = 49016;
    private static final int FLOOR = TestLayers.worldY(1, 150);
    private static final int DEPTH = 20;
    private static final int RACK = 200;
    private static final int TICKS = 600;
    /** How far west of the upper pod a test stages anything. */
    private static final int FAR = 36;

    private static final String LINE = "deepcharter.pod.lining.crew_below";
    private static final String BOILED = "deepcharter.pod.lining.crew_below_boiled";

    /** The staged world of one test: the upper pod, who flies it, and the pods below. */
    private static final class Site {
        private final ServerLevel level;
        private final int x;
        private final List<MockPlayer> players = new ArrayList<>();
        private final List<PodEntity> pods = new ArrayList<>();

        private Site(ServerLevel level, int x) {
            this.level = level;
            this.x = x;
        }

        /** Rock under an open room as wide as the upper pod and the column east of it. */
        private void build() {
            RoomCarver.carve(level, x - 14, x + 4, FLOOR - DEPTH - 1, FLOOR - 1, Z - 4, Z + 3, Blocks.STONE);
            RoomCarver.carve(level, x - 14, x + 4, FLOOR, FLOOR + 6, Z - 4, Z + 3, Blocks.STONE);
            open(x - 1, x + 1, FLOOR, FLOOR + 6);
        }

        private void open(int lowX, int highX, int lowY, int highY) {
            RoomCarver.carve(level, lowX, highX, lowY, highY, Z - 1, Z, Blocks.AIR);
        }

        private void lava(int atX, int atY) {
            level.setBlock(new BlockPos(atX, atY, Z - 1), Blocks.LAVA.defaultBlockState(), 3);
        }

        private boolean isBrick(int atX, int atY) {
            return level.getBlockState(new BlockPos(atX, atY, Z - 1)).is(SlagBrick.BLOCK);
        }

        private long bricks(int lowX, int highX, int lowY, int highY) {
            return BlockPos.betweenClosedStream(lowX, lowY, Z - 1, highX, highY, Z)
                    .filter(cell -> level.getBlockState(cell).is(SlagBrick.BLOCK))
                    .count();
        }

        private PodEntity pod(int atX, int feetY) {
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(atX, feetY, Z);
            level.addFreshEntity(pod);
            pods.add(pod);
            return pod;
        }

        private MockPlayer board(GameTestHelper helper, PodEntity pod) {
            MockPlayer player = MockPlayers.join(helper, "Crew " + PLAYERS.incrementAndGet());
            player.player().setGameMode(GameType.SURVIVAL);
            players.add(player);
            player.teleportTo(level, pod.position(), 0f, 0f);
            if (!player.player().startRiding(pod)) {
                throw failure(helper, "a player could not mount their pod");
            }
            return player;
        }

        private void end(GameTestHelper helper) {
            players.forEach(MockPlayer::leave);
            pods.forEach(PodEntity::discard);
            helper.succeed();
        }
    }

    /** A pod with a liner of tier 1 and its pilot, with the next ring due. */
    private static PodEntity liner(GameTestHelper helper, Site site) {
        PodEntity pod = site.pod(site.x, FLOOR);
        MockPlayer pilot = site.board(helper, pod);
        ScannerPods.fit(helper.getLevel().getServer(), pilot.player(), pod, ComponentTrack.LINER, 1);
        PodLining.modify(pod, state -> LiningStocks.state(0, RACK, 0, false, false));
        pod.setAttached(
                PodLiner.STATE,
                Versioned.of(new PodLiner.State(Optional.of(new PodLiner.Anchor(FLOOR + 4, site.x - 1, Z - 1)))));
        return pod;
    }

    private static boolean rungAt(PodEntity pod, int feetY) {
        return Versioned.readable(pod, PodLiner.STATE)
                .orElseThrow()
                .anchor()
                .filter(anchor -> anchor.feetY() == feetY)
                .isPresent();
    }

    private static long toldTimes(Site site) {
        return toldTimes(site, LINE);
    }

    private static long toldTimes(Site site, String key) {
        return told(site.players.getFirst()).stream()
                .filter(line -> line.getKey().equals(key))
                .count();
    }

    /** The crew-below lines on the action bar of {@code player}, oldest first. */
    private static List<TranslatableContents> told(MockPlayer player) {
        player.readSent();
        return player.actionBarMessages().stream()
                .map(Component::getContents)
                .filter(TranslatableContents.class::isInstance)
                .map(TranslatableContents.class::cast)
                .filter(line -> line.getKey().equals(LINE) || line.getKey().equals(BOILED))
                .toList();
    }

    private interface Stage {
        void set(Site site);
    }

    private interface Check {
        /** Returns once it has seen what it waits for, true to end the test. */
        boolean at(Site site);
    }

    private static void staged(GameTestHelper helper, int x, Stage stage, Check check) {
        ServerLevel level = TestLayers.level(helper, 1);
        Site site = new Site(level, x);
        boolean[] built = {false};
        boolean[] done = {false};
        int[] ticking = {0};
        Runnable ready = () -> {
            if (++ticking[0] == 2) {
                site.build();
                stage.set(site);
                built[0] = true;
            }
        };
        FarChunks.awaitEntityTicking(helper, level, new BlockPos(x, FLOOR, Z), ready);
        FarChunks.awaitEntityTicking(helper, level, new BlockPos(x - FAR, FLOOR, Z), ready);
        TestTicks.each(helper, () -> {
            if (built[0] && !done[0] && check.at(site)) {
                done[0] = true;
                site.end(helper);
            }
        });
    }

    /** A shaft from the floor down to a pod {@code down} rows below, over columns {@code atX - 1} and {@code atX}. */
    private static PodEntity crewBelow(GameTestHelper helper, Site site, int atX, int down) {
        RoomCarver.carve(site.level, atX - 1, atX, FLOOR - down - 1, FLOOR - down - 1, Z - 1, Z, Blocks.STONE);
        site.open(atX - 1, atX, FLOOR - down, FLOOR - 1);
        PodEntity below = site.pod(atX, FLOOR - down);
        site.board(helper, below);
        return below;
    }

    /** The shaft lies a block aside, and the upper pod sinks past the rows it lined first. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theShaftBesideStaysOpenForTheNextRingToo(GameTestHelper helper) {
        int x = 5000;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (upper.size() == 1 && rungAt(upper.getFirst(), FLOOR)) {
                        if (!site.isBrick(x + 1, FLOOR)) {
                            throw failure(helper, "the first ring was not laid east of the pod");
                        }
                        // The slabs the drill would take, so the pod sinks to where its next ring falls due.
                        site.open(x, x, FLOOR - 4, FLOOR - 1);
                        // That carve sealed the lava in its shell (RoomSeal).
                        site.lava(x - 1, FLOOR - 1);
                        upper.add(upper.getFirst());
                        return false;
                    }
                    if (upper.size() < 2 || !rungAt(upper.getFirst(), FLOOR - 4)) {
                        return false;
                    }
                    long shaft = site.bricks(x - 2, x - 1, FLOOR - 12, FLOOR - 1);
                    if (shaft > 0 || toldTimes(site) != 1) {
                        throw failure(
                                helper,
                                "two rings should leave the shaft open and tell the pilot once: %s bricks in it, told %s times",
                                shaft,
                                toldTimes(site));
                    }
                    return true;
                });
    }

    /** The crew went down, then sideways: it is not under the pod, and the shaft it came down is. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theFloorOverAShaftStaysOpenForACrewThatWentAside(GameTestHelper helper) {
        int x = 5096;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    site.open(x - 2, x - 1, FLOOR - 9, FLOOR - 1);
                    site.open(x - 10, x - 1, FLOOR - 9, FLOOR - 7);
                    site.board(helper, site.pod(x - 9, FLOOR - 9));
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 1, FLOOR - 1)) {
                        throw failure(helper, "the liner bricked the shaft of a crew that went down and aside");
                    }
                    return true;
                });
    }

    /** Lava with a source beneath it is a lake and no shaft: the floor is lined as ever. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theFloorOverALakeIsLinedWithACrewAside(GameTestHelper helper) {
        int x = 5192;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    site.open(x - 10, x - 9, FLOOR - 9, FLOOR - 7);
                    site.board(helper, site.pod(x - 9, FLOOR - 9));
                    site.lava(x - 1, FLOOR - 2);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (!site.isBrick(x - 1, FLOOR - 1) || toldTimes(site) != 0) {
                        throw failure(helper, "the floor over a lake should be lined, with no line about a crew");
                    }
                    return true;
                });
    }

    /** A crew whose pod is under the ring's column alone, one block past the upper pod's. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aCrewOneBlockAsideKeepsItsShaft(GameTestHelper helper) {
        int x = 5288;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    crewBelow(helper, site, x - 2, 6);
                    site.lava(x - 2, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 2, FLOOR - 1) || toldTimes(site) != 1) {
                        throw failure(
                                helper,
                                "the lava over the crew should stay, and the pilot be told once: told %s times",
                                toldTimes(site));
                    }
                    return true;
                });
    }

    /** Over the crew's own box no depth is too far: pods never drill up. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aCrewSeventyRowsDownTheSameShaftKeepsIt(GameTestHelper helper) {
        int x = 5384;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    crewBelow(helper, site, x - 1, 70);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 1, FLOOR - 1)) {
                        throw failure(helper, "the liner bricked the shaft of a crew 70 rows down it");
                    }
                    return true;
                });
    }

    /**
     * A short shaft under the upper pod's floor, and a crewed pod {@code down} rows below in a room of its own with
     * its centre {@code across} blocks west of the lava: only the floor clause can leave the cell open.
     */
    private static void aside(GameTestHelper helper, int x, int across, int down, boolean covered) {
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    int atX = x - 1 - across;
                    crewBelow(helper, site, atX, down);
                    // The upper part of the crew's own carve is rock again, so it is not under its shaft.
                    RoomCarver.carve(site.level, atX - 1, atX, FLOOR - down + 3, FLOOR - 1, Z - 1, Z, Blocks.STONE);
                    site.open(x - 2, x - 1, FLOOR - 3, FLOOR - 1);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 1, FLOOR - 1) != covered) {
                        throw failure(
                                helper,
                                "over a crew %s across and %s down the floor should be covered: %s",
                                across,
                                down,
                                covered);
                    }
                    return true;
                });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aCrewGoneTwentyFiveAcrossKeepsTheFloorOpen(GameTestHelper helper) {
        aside(helper, 5480, 25, 9, false);
    }

    /** The rows are counted from the top of the lower pod, 3 over its feet: the 64th is left open. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theSixtyFourthRowOverAnAsideCrewStaysOpen(GameTestHelper helper) {
        aside(helper, 5672, 9, 67, false);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theSixtyFifthRowOverAnAsideCrewIsCovered(GameTestHelper helper) {
        aside(helper, 5768, 9, 68, true);
    }

    /** The lower Mole reaches 0.95 past its centre: it is within 32 of the lava with its centre 32 west, not 33. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void thirtyTwoBlocksAcrossStaysOpen(GameTestHelper helper) {
        aside(helper, 5864, 32, 9, false);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void thirtyThreeBlocksAcrossIsCovered(GameTestHelper helper) {
        aside(helper, 5960, 33, 9, true);
    }

    /** A tug's own box is under none of the cells; the wreck on its cable, wider, is under the lava. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theWreckOnACrewsCableCountsAsTheCrew(GameTestHelper helper) {
        int x = 6056;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    // Rock under the floor, so the floor clause does not apply.
                    site.open(x - 5, x - 1, FLOOR - 9, FLOOR - 7);
                    PodEntity tug = TestEntities.create(PodRegistry.TUG, site.level);
                    tug.setPos(x - 4.5, FLOOR - 9, Z - 0.5);
                    site.level.addFreshEntity(tug);
                    site.pods.add(tug);
                    site.board(helper, tug);
                    PodTowing.attach(tug, site.pod(x - 1, FLOOR - 9));
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 1, FLOOR - 1)) {
                        throw failure(helper, "the liner bricked over the wreck on a crew's cable");
                    }
                    return true;
                });
    }

    /** Cells left open with no lava in them are no news. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void openCellsWithNoLavaInThemAreNotTold(GameTestHelper helper) {
        int x = 5576;
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                x,
                site -> {
                    upper.add(liner(helper, site));
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x + 1, FLOOR);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    long shaft = site.bricks(x - 2, x - 1, FLOOR - 12, FLOOR - 1);
                    if (shaft > 0 || !site.isBrick(x + 1, FLOOR) || toldTimes(site) != 0) {
                        throw failure(
                                helper,
                                "the dry shaft stays open with nothing told: %s bricks in it, told %s times",
                                shaft,
                                toldTimes(site));
                    }
                    return true;
                });
    }

    private static PodEntity cooled(GameTestHelper helper, Site site) {
        PodEntity pod = site.pod(site.x, FLOOR);
        MockPlayer pilot = site.board(helper, pod);
        ScannerPods.fit(helper.getLevel().getServer(), pilot.player(), pod, ComponentTrack.COOLANT, 2);
        PodCoolant.setQuenches(pod, PodCoolant.capacityAt(2));
        return pod;
    }

    /** The lava at the hull is quenched: to the layer's rock, but to air where rock would plug a crew's way up. */
    private static void atTheHull(GameTestHelper helper, int x, boolean crewed) {
        List<PodEntity> upper = new ArrayList<>();
        BlockPos floor = new BlockPos(x - 1, FLOOR - 1, Z - 1);
        staged(
                helper,
                x,
                site -> {
                    upper.add(cooled(helper, site));
                    if (crewed) {
                        crewBelow(helper, site, x - 1, 12);
                    }
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    PodEntity pod = upper.getFirst();
                    if (PodCoolant.quenches(pod) == PodCoolant.capacityAt(2)) {
                        return false;
                    }
                    var found = site.level.getBlockState(floor);
                    if (crewed ? !found.isAir() : !found.is(PodCoolant.rockAt(pod))) {
                        throw failure(helper, "crewed %s below, the quenched lava left %s", crewed, found);
                    }
                    return true;
                });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAtTheHullPlugsNoShaftOverACrew(GameTestHelper helper) {
        atTheHull(helper, 6344, true);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAtTheHullSetsRockWithNobodyBelow(GameTestHelper helper) {
        atTheHull(helper, 6440, false);
    }

    /** The same for the lava the nozzles reach ahead of the drill, in the shaft beside the bore. */
    private static void ahead(GameTestHelper helper, int x, boolean crewed, Input drill) {
        List<PodEntity> upper = new ArrayList<>();
        BlockPos beside = new BlockPos(x - 2, FLOOR - 1, Z - 1);
        staged(
                helper,
                x,
                site -> {
                    if (crewed) {
                        site.open(x - 3, x - 2, FLOOR - 12, FLOOR - 2);
                        site.board(helper, site.pod(x - 2, FLOOR - 12));
                    }
                    PodEntity pod = cooled(helper, site);
                    if (drill == FORWARD) {
                        pod.setYRot(Direction.WEST.toYRot());
                    }
                    site.players.getLast().setInput(drill);
                    upper.add(pod);
                    site.lava(x - 2, FLOOR - 1);
                },
                site -> {
                    PodEntity pod = upper.getFirst();
                    if (PodCoolant.quenches(pod) == PodCoolant.capacityAt(2)) {
                        return false;
                    }
                    var found = site.level.getBlockState(beside);
                    if (crewed ? !found.isAir() : !found.is(PodCoolant.rockAt(pod))) {
                        throw failure(helper, "crewed %s below, the lava ahead was left as %s", crewed, found);
                    }
                    return true;
                });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAheadPlugsNoShaftOverACrew(GameTestHelper helper) {
        ahead(helper, 6152, true, SPRINT);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAheadSetsRockWithNobodyBelow(GameTestHelper helper) {
        ahead(helper, 6248, false, SPRINT);
    }

    /**
     * A crew under a rock roof, half a block over in z, with a source two blocks out: the lava flows back over the roof
     * again and again.
     */
    private static void roofedFlood(GameTestHelper helper, Site site) {
        int x = site.x;
        RoomCarver.carve(site.level, x - 2, x - 1, FLOOR - 9, FLOOR - 7, Z - 2, Z - 1, Blocks.AIR);
        PodEntity below = site.pod(x - 1, FLOOR - 9);
        below.setPos(x - 1, FLOOR - 9, Z - 1);
        site.board(helper, below);
        for (int z = Z - 3; z <= Z - 1; z++) {
            site.level.setBlock(new BlockPos(x - 1, FLOOR - 1, z), Blocks.LAVA.defaultBlockState(), 3);
        }
    }

    /** The drill going sideways, west: the lava of the next slab's floor is over the crew's shaft. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAheadOfASidewaysDrillPlugsNoShaftOverACrew(GameTestHelper helper) {
        ahead(helper, 6536, true, FORWARD);
    }

    /** The nozzles boil the lava of a roofed flood off each time, so the hull holds while the rack lasts. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void lavaThatComesBackOverACrewIsBoiledOffEachTime(GameTestHelper helper) {
        int x = 6632;
        List<PodEntity> upper = new ArrayList<>();
        int[] ticks = {0};
        staged(
                helper,
                x,
                site -> {
                    upper.add(cooled(helper, site));
                    roofedFlood(helper, site);
                },
                site -> {
                    if (++ticks[0] < 200) {
                        return false;
                    }
                    PodEntity pod = upper.getFirst();
                    int left = PodCoolant.quenches(pod);
                    float lost = pod.maxHull() - pod.hull();
                    // Each contact costs the prime's burn, 2.5 hull at tier 2.
                    if (left == 0
                            || left >= PodCoolant.capacityAt(2) - 2
                            || lost > 20f
                            || toldTimes(site, BOILED) != 1) {
                        throw failure(
                                helper,
                                "the lava should be boiled off each time with the hull held and one line: %s quenches left, %s hull lost, told %s times",
                                left,
                                lost,
                                toldTimes(site, BOILED));
                    }
                    return true;
                });
    }

    /**
     * A pod with a liner and coolant over a crew: the liner's line comes with its ring, and the coolant's, which says
     * to move off, is not held back by it. Each names the 9 m down to the top of a pod 12 rows below. With {@code
     * operatorOnly} the one aboard sits at the launcher.
     */
    private static void bothLines(GameTestHelper helper, int x, boolean operatorOnly) {
        List<PodEntity> upper = new ArrayList<>();
        int[] quenched = {-1};
        int[] ticks = {0};
        staged(
                helper,
                x,
                site -> {
                    site.open(x - 2, x + 1, FLOOR, FLOOR + 6);
                    if (operatorOnly) {
                        RoomCarver.carve(site.level, x - 2, x + 1, FLOOR, FLOOR + 3, Z - 2, Z + 1, Blocks.AIR);
                    }
                    PodEntity pod =
                            TestEntities.create(operatorOnly ? PodRegistry.BADGER : PodRegistry.POD, site.level);
                    pod.setPos(x, FLOOR, Z);
                    site.level.addFreshEntity(pod);
                    site.pods.add(pod);
                    MockPlayer pilot = site.board(helper, pod);
                    MinecraftServer server = helper.getLevel().getServer();
                    ScannerPods.fit(server, pilot.player(), pod, ComponentTrack.LINER, 1);
                    ScannerPods.fit(server, pilot.player(), pod, ComponentTrack.COOLANT, 2);
                    PodCoolant.setQuenches(pod, PodCoolant.capacityAt(2));
                    PodLining.modify(pod, state -> LiningStocks.state(0, RACK, 0, false, false));
                    PodFootprint foot = PodFootprint.of(pod);
                    pod.setAttached(
                            PodLiner.STATE,
                            Versioned.of(new PodLiner.State(
                                    Optional.of(new PodLiner.Anchor(FLOOR + 4, foot.lowX(), foot.lowZ())))));
                    if (operatorOnly) {
                        // A pod just spawned has not landed yet, and no pilot leaves the controls in the air.
                        pod.setOnGround(true);
                        PodSeats.swap(pod, pilot.player());
                        if (pod.getControllingPassenger() != null || PodSeats.onWatch(pod) != pilot.player()) {
                            throw failure(helper, "the lone rider should be at the launcher");
                        }
                    }
                    upper.add(pod);
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (quenched[0] < 0 && PodCoolant.quenches(upper.getFirst()) < PodCoolant.capacityAt(2)) {
                        quenched[0] = ticks[0];
                    }
                    // 2 s after the first quench the line to move off is there.
                    if (quenched[0] < 0 ? ++ticks[0] < 100 : ++ticks[0] < quenched[0] + 40) {
                        return false;
                    }
                    List<TranslatableContents> lines = told(site.players.getFirst());
                    if (quenched[0] < 0
                            || !lines.stream()
                                    .map(TranslatableContents::getKey)
                                    .toList()
                                    .equals(List.of(LINE, BOILED))
                            || !lines.stream()
                                    .allMatch(line -> Integer.valueOf(9).equals(line.getArgs()[0]))) {
                        throw failure(
                                helper,
                                "the liner's line, then the coolant's, 9 m in each: quenched at tick %s, told %s",
                                quenched[0],
                                lines);
                    }
                    return true;
                });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void moveOffIsNotSwallowedByTheLinersLine(GameTestHelper helper) {
        bothLines(helper, 6728, false);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void anOperatorAloneAboardReadsBothLines(GameTestHelper helper) {
        bothLines(helper, 6824, true);
    }

    /** The rock that would have saved the pod would have shut the crew in: once the rack is dry the hull burns. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aDryRackOverACrewLetsTheHullBurn(GameTestHelper helper) {
        int x = 6920;
        List<PodEntity> upper = new ArrayList<>();
        float[] dry = {-1f};
        int[] ticks = {0};
        staged(
                helper,
                x,
                site -> {
                    PodEntity pod = cooled(helper, site);
                    PodCoolant.setQuenches(pod, 2);
                    upper.add(pod);
                    roofedFlood(helper, site);
                },
                site -> {
                    PodEntity pod = upper.getFirst();
                    if (PodCoolant.quenches(pod) > 0) {
                        return false;
                    }
                    if (dry[0] < 0f) {
                        dry[0] = pod.hull();
                    }
                    if (++ticks[0] < 100) {
                        return false;
                    }
                    if (!pod.hullBurning() || dry[0] - pod.hull() < 20f) {
                        throw failure(
                                helper,
                                "with a dry rack the lava should burn the hull: burning %s, %s hull lost since",
                                pod.hullBurning(),
                                dry[0] - pod.hull());
                    }
                    return true;
                });
    }

    /** A ring due after the coolant's line says nothing: "lining by hand" would not be what to do about it now. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theLinersLineIsHeldBackAfterTheCoolants(GameTestHelper helper) {
        int x = 7016;
        List<PodEntity> upper = new ArrayList<>();
        boolean[] due = {false};
        staged(
                helper,
                x,
                site -> {
                    PodEntity pod = cooled(helper, site);
                    ScannerPods.fit(
                            helper.getLevel().getServer(),
                            site.players.getFirst().player(),
                            pod,
                            ComponentTrack.LINER,
                            1);
                    PodLining.modify(pod, state -> LiningStocks.state(0, RACK, 0, false, false));
                    upper.add(pod);
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    PodEntity pod = upper.getFirst();
                    if (!due[0]) {
                        if (toldTimes(site, BOILED) == 1) {
                            site.lava(x - 1, FLOOR - 1);
                            pod.setAttached(
                                    PodLiner.STATE,
                                    Versioned.of(new PodLiner.State(
                                            Optional.of(new PodLiner.Anchor(FLOOR + 4, x - 1, Z - 1)))));
                            due[0] = true;
                        }
                        return false;
                    }
                    if (!rungAt(pod, FLOOR)) {
                        return false;
                    }
                    if (toldTimes(site) != 0) {
                        throw failure(helper, "the liner's line should be held back after the coolant's");
                    }
                    return true;
                });
    }
}
