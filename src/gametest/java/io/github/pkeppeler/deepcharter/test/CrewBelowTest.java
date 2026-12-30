package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.creature.PlayerHolds;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.CrewCellsProbe;
import io.github.pkeppeler.deepcharter.pod.PodCoolant;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodLiner;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OddPods;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the rule that nothing that works by itself closes the way up of a crew below (#2743): the
 * liner and the coolant beside, under and past a second pod, and the lines that tell the upper pilot. In layer 1. Each
 * test has its own {@link Plot}. The upper pod is a Mole at {@code x}, so its columns are {@code x - 1} and {@code x}
 * and it rests on the column at {@code x} where a shaft opens under the other.
 */
public class CrewBelowTest {
    private static final AtomicInteger PLAYERS = new AtomicInteger();

    private static final int FLOOR = TestLayers.worldY(1, 150);
    private static final int DEPTH = 20;
    private static final int RACK = 200;
    private static final int TICKS = 600;
    /** How far west of the upper pod a test stages anything. */
    private static final int FAR = 40;

    /**
     * Where one test stages. The plots are a grid and no row: its neighbours share the chunks round their forced ones,
     * and the class waits for far less new world (#2794). East to west, the crews of one, at most {@link #FAR} blocks
     * west of its upper pod, stay more than the 32 blocks aside clear of the next one's cells; north to south the rows
     * are further apart than that on their own. Never one plot under another: a crew keeps the cells over its own
     * box open however far up they are. {@link FarChunks} forces one chunk for each position, so every row's z is one
     * whose room, z - 4 to z + 3, lies in a single chunk.
     */
    private record Plot(int x, int z) {
        private static final int COLUMNS = 5;

        static Plot of(int number) {
            return new Plot(5000 + 80 * (number % COLUMNS), 49020 + 40 * (number / COLUMNS));
        }
    }

    /** The test that stages on each plot: two on one plot would read each other's blocks and pass or fail by chance. */
    private static final Map<Plot, String> TAKEN = new ConcurrentHashMap<>();

    private static final String LINE = "deepcharter.pod.lining.crew_below";
    private static final String BOILED = "deepcharter.pod.lining.crew_below_boiled";
    private static final String BESIDE = "deepcharter.pod.lining.crew_beside";
    private static final String BESIDE_BOILED = "deepcharter.pod.lining.crew_beside_boiled";

    /** The staged world of one test: the upper pod, who flies it, and the pods below. */
    private static final class Site {
        private final ServerLevel level;
        private final int x;
        private final int z;
        private final List<MockPlayer> players = new ArrayList<>();
        private final List<PodEntity> pods = new ArrayList<>();

        private Site(ServerLevel level, Plot plot) {
            this.level = level;
            this.x = plot.x();
            this.z = plot.z();
        }

        /** Rock under an open room as wide as the upper pod and the column east of it. */
        private void build() {
            RoomCarver.carve(level, x - 14, x + 4, FLOOR - DEPTH - 1, FLOOR - 1, z - 4, z + 3, Blocks.STONE);
            RoomCarver.carve(level, x - 14, x + 4, FLOOR, FLOOR + 6, z - 4, z + 3, Blocks.STONE);
            open(x - 1, x + 1, FLOOR, FLOOR + 6);
        }

        private void open(int lowX, int highX, int lowY, int highY) {
            RoomCarver.carve(level, lowX, highX, lowY, highY, z - 1, z, Blocks.AIR);
        }

        private void lava(int atX, int atY) {
            level.setBlock(new BlockPos(atX, atY, z - 1), Blocks.LAVA.defaultBlockState(), 3);
        }

        private boolean isBrick(int atX, int atY) {
            return level.getBlockState(new BlockPos(atX, atY, z - 1)).is(SlagBrick.BLOCK);
        }

        private long bricks(int lowX, int highX, int lowY, int highY) {
            return BlockPos.betweenClosedStream(lowX, lowY, z - 1, highX, highY, z)
                    .filter(cell -> level.getBlockState(cell).is(SlagBrick.BLOCK))
                    .count();
        }

        private PodEntity pod(int atX, int feetY) {
            return pod(PodRegistry.POD, atX, feetY, z);
        }

        private PodEntity pod(EntityType<PodEntity> type, double atX, double feetY, double atZ) {
            PodEntity pod = TestEntities.create(type, level);
            pod.setPos(atX, feetY, atZ);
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
        fitLiner(helper, site.board(helper, pod), pod);
        ringDue(pod);
        return pod;
    }

    private static void fitLiner(GameTestHelper helper, MockPlayer pilot, PodEntity pod) {
        ScannerPods.fit(helper.getLevel().getServer(), pilot.player(), pod, ComponentTrack.LINER, 1);
        PodLining.modify(pod, state -> LiningStocks.state(0, RACK, 0, false, false));
    }

    private static void ringDue(PodEntity pod) {
        PodFootprint foot = PodFootprint.of(pod);
        pod.setAttached(
                PodLiner.STATE,
                Versioned.of(
                        new PodLiner.State(Optional.of(new PodLiner.Anchor(FLOOR + 4, foot.lowX(), foot.lowZ())))));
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
                .filter(line -> Set.of(LINE, BOILED, BESIDE, BESIDE_BOILED).contains(line.getKey()))
                .toList();
    }

    private interface Stage {
        void set(Site site);
    }

    private interface Check {
        /** Returns once it has seen what it waits for, true to end the test. */
        boolean at(Site site);
    }

    private static void staged(GameTestHelper helper, Plot plot, Stage stage, Check check) {
        String test = MockPlayers.testInfo(helper).id().toString();
        String holder = TAKEN.putIfAbsent(plot, test);
        if (holder != null && !holder.equals(test)) {
            throw new IllegalStateException(
                    "%s is taken by %s: give %s a plot no other test uses".formatted(plot, holder, test));
        }
        ServerLevel level = TestLayers.level(helper, 1);
        Site site = new Site(level, plot);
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
        FarChunks.awaitEntityTicking(helper, level, new BlockPos(plot.x(), FLOOR, plot.z()), ready);
        FarChunks.awaitEntityTicking(helper, level, new BlockPos(plot.x() - FAR, FLOOR, plot.z()), ready);
        TestTicks.each(helper, () -> {
            if (built[0] && !done[0] && check.at(site)) {
                done[0] = true;
                site.end(helper);
            }
        });
    }

    /** A shaft from the floor down to a pod {@code down} rows below, over columns {@code atX - 1} and {@code atX}. */
    private static PodEntity crewBelow(GameTestHelper helper, Site site, int atX, int down) {
        RoomCarver.carve(
                site.level, atX - 1, atX, FLOOR - down - 1, FLOOR - down - 1, site.z - 1, site.z, Blocks.STONE);
        site.open(atX - 1, atX, FLOOR - down, FLOOR - 1);
        PodEntity below = site.pod(atX, FLOOR - down);
        site.board(helper, below);
        return below;
    }

    /** The shaft lies a block aside, and the upper pod sinks past the rows it lined first. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theShaftBesideStaysOpenForTheNextRingToo(GameTestHelper helper) {
        Plot plot = Plot.of(0);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        boolean[] sunk = {false};
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!sunk[0] && rungAt(upper.getFirst(), FLOOR)) {
                        if (!site.isBrick(x + 1, FLOOR)) {
                            throw failure(helper, "the first ring was not laid east of the pod");
                        }
                        // The slabs the drill would take, so the pod sinks to where its next ring falls due.
                        site.open(x, x, FLOOR - 4, FLOOR - 1);
                        // That carve sealed the lava in its shell (RoomSeal).
                        site.lava(x - 1, FLOOR - 1);
                        sunk[0] = true;
                        return false;
                    }
                    if (!sunk[0] || !rungAt(upper.getFirst(), FLOOR - 4)) {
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
        Plot plot = Plot.of(1);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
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
        Plot plot = Plot.of(2);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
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
        Plot plot = Plot.of(3);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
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
        Plot plot = Plot.of(4);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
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
    private static void aside(GameTestHelper helper, Plot plot, int across, int down, boolean covered) {
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    int atX = x - 1 - across;
                    crewBelow(helper, site, atX, down);
                    // The upper part of the crew's own carve is rock again, so it is not under its shaft.
                    RoomCarver.carve(
                            site.level, atX - 1, atX, FLOOR - down + 3, FLOOR - 1, site.z - 1, site.z, Blocks.STONE);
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
        aside(helper, Plot.of(5), 25, 9, false);
    }

    /** The rows are counted from the top of the lower pod, 3 over its feet: the 64th is left open. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theSixtyFourthRowOverAnAsideCrewStaysOpen(GameTestHelper helper) {
        aside(helper, Plot.of(7), 9, 67, false);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theSixtyFifthRowOverAnAsideCrewIsCovered(GameTestHelper helper) {
        aside(helper, Plot.of(8), 9, 68, true);
    }

    /** The lower Mole reaches 0.95 past its centre: it is within 32 of the lava with its centre 32 west, not 33. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void thirtyTwoBlocksAcrossStaysOpen(GameTestHelper helper) {
        aside(helper, Plot.of(9), 32, 9, false);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void thirtyThreeBlocksAcrossIsCovered(GameTestHelper helper) {
        aside(helper, Plot.of(10), 33, 9, true);
    }

    /** A tug's own box is under none of the cells; the wreck on its cable, wider, is under the lava. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theWreckOnACrewsCableCountsAsTheCrew(GameTestHelper helper) {
        Plot plot = Plot.of(11);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    // Rock under the floor, so the floor clause does not apply.
                    site.open(x - 5, x - 1, FLOOR - 9, FLOOR - 7);
                    PodEntity tug = site.pod(PodRegistry.TUG, x - 4.5, FLOOR - 9, site.z - 0.5);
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
        Plot plot = Plot.of(6);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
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
        fitCoolant(helper, site.board(helper, pod), pod);
        return pod;
    }

    private static void fitCoolant(GameTestHelper helper, MockPlayer pilot, PodEntity pod) {
        ScannerPods.fit(helper.getLevel().getServer(), pilot.player(), pod, ComponentTrack.COOLANT, 2);
        PodCoolant.setQuenches(pod, PodCoolant.capacityAt(2));
    }

    /** Waits for a quench, which leaves {@code cell} as air over a crew and as the layer's rock with nobody below. */
    private static Check quenched(GameTestHelper helper, List<PodEntity> upper, BlockPos cell, boolean crewed) {
        return site -> {
            PodEntity pod = upper.getFirst();
            if (PodCoolant.quenches(pod) == PodCoolant.capacityAt(2)) {
                return false;
            }
            var found = site.level.getBlockState(cell);
            if (crewed ? !found.isAir() : !found.is(PodCoolant.rockAt(pod))) {
                throw failure(helper, "crewed %s below, the quenched lava left %s", crewed, found);
            }
            return true;
        };
    }

    /** The lava at the hull is quenched: to the layer's rock, but to air where rock would plug a crew's way up. */
    private static void atTheHull(GameTestHelper helper, Plot plot, boolean crewed) {
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        BlockPos floor = new BlockPos(x - 1, FLOOR - 1, plot.z() - 1);
        staged(
                helper,
                plot,
                site -> {
                    upper.add(cooled(helper, site));
                    if (crewed) {
                        crewBelow(helper, site, x - 1, 12);
                    }
                    site.lava(x - 1, FLOOR - 1);
                },
                quenched(helper, upper, floor, crewed));
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAtTheHullPlugsNoShaftOverACrew(GameTestHelper helper) {
        atTheHull(helper, Plot.of(14), true);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAtTheHullSetsRockWithNobodyBelow(GameTestHelper helper) {
        atTheHull(helper, Plot.of(15), false);
    }

    /** The same for the lava the nozzles reach ahead of the drill, in the shaft beside the bore. */
    private static void ahead(GameTestHelper helper, Plot plot, boolean crewed, Input drill) {
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        BlockPos beside = new BlockPos(x - 2, FLOOR - 1, plot.z() - 1);
        staged(
                helper,
                plot,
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
                quenched(helper, upper, beside, crewed));
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAheadPlugsNoShaftOverACrew(GameTestHelper helper) {
        ahead(helper, Plot.of(12), true, SPRINT);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAheadSetsRockWithNobodyBelow(GameTestHelper helper) {
        ahead(helper, Plot.of(13), false, SPRINT);
    }

    /**
     * A crew under a rock roof, half a block over in z, with a source two blocks out: the lava flows back over the roof
     * again and again.
     */
    private static void roofedFlood(GameTestHelper helper, Site site) {
        int x = site.x;
        RoomCarver.carve(site.level, x - 2, x - 1, FLOOR - 9, FLOOR - 7, site.z - 2, site.z - 1, Blocks.AIR);
        PodEntity below = site.pod(x - 1, FLOOR - 9);
        below.setPos(x - 1, FLOOR - 9, site.z - 1);
        site.board(helper, below);
        for (int z = site.z - 3; z <= site.z - 1; z++) {
            site.level.setBlock(new BlockPos(x - 1, FLOOR - 1, z), Blocks.LAVA.defaultBlockState(), 3);
        }
    }

    /** The drill going sideways, west: the lava of the next slab's floor is over the crew's shaft. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantAheadOfASidewaysDrillPlugsNoShaftOverACrew(GameTestHelper helper) {
        ahead(helper, Plot.of(16), true, FORWARD);
    }

    /** The nozzles boil the lava of a roofed flood off each time, so the hull holds while the rack lasts. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void lavaThatComesBackOverACrewIsBoiledOffEachTime(GameTestHelper helper) {
        Plot plot = Plot.of(17);
        List<PodEntity> upper = new ArrayList<>();
        int[] ticks = {0};
        staged(
                helper,
                plot,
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
     * to move off, is not held back by it. Each names the 12 m from its own feet to those of a pod 12 rows below.
     * With {@code operatorOnly} the one aboard sits at the launcher.
     */
    private static void bothLines(GameTestHelper helper, Plot plot, boolean operatorOnly) {
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        int[] quenched = {-1};
        int[] ticks = {0};
        staged(
                helper,
                plot,
                site -> {
                    site.open(x - 2, x + 1, FLOOR, FLOOR + 6);
                    if (operatorOnly) {
                        RoomCarver.carve(
                                site.level, x - 2, x + 1, FLOOR, FLOOR + 3, site.z - 2, site.z + 1, Blocks.AIR);
                    }
                    PodEntity pod = site.pod(operatorOnly ? PodRegistry.BADGER : PodRegistry.POD, x, FLOOR, site.z);
                    MockPlayer pilot = site.board(helper, pod);
                    fitLiner(helper, pilot, pod);
                    fitCoolant(helper, pilot, pod);
                    ringDue(pod);
                    if (operatorOnly) {
                        // A pod just spawned has not landed yet, and no pilot leaves the controls in the air.
                        pod.setOnGround(true);
                        PodSeats.swap(pod, pilot.player(), PodSeat.OPERATOR);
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
                                    .allMatch(line -> Integer.valueOf(12).equals(line.getArgs()[0]))) {
                        throw failure(
                                helper,
                                "the liner's line, then the coolant's, 12 m in each: quenched at tick %s, told %s",
                                quenched[0],
                                lines);
                    }
                    return true;
                });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void moveOffIsNotSwallowedByTheLinersLine(GameTestHelper helper) {
        bothLines(helper, Plot.of(18), false);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void anOperatorAloneAboardReadsBothLines(GameTestHelper helper) {
        bothLines(helper, Plot.of(19), true);
    }

    /** The rock that would have saved the pod would have shut the crew in: once the rack is dry the hull burns. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aDryRackOverACrewLetsTheHullBurn(GameTestHelper helper) {
        Plot plot = Plot.of(20);
        List<PodEntity> upper = new ArrayList<>();
        float[] dry = {-1f};
        int[] ticks = {0};
        staged(
                helper,
                plot,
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
        Plot plot = Plot.of(21);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        boolean[] due = {false};
        staged(
                helper,
                plot,
                site -> {
                    PodEntity pod = cooled(helper, site);
                    fitLiner(helper, site.players.getFirst(), pod);
                    upper.add(pod);
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    PodEntity pod = upper.getFirst();
                    if (!due[0]) {
                        if (toldTimes(site, BOILED) == 1) {
                            site.lava(x - 1, FLOOR - 1);
                            ringDue(pod);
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

    /** A room for a pod west of the upper pod, with its feet {@code down} rows below, and the pod in it, crewed. */
    private static PodEntity crewAside(GameTestHelper helper, Site site, int atX, int down) {
        RoomCarver.carve(site.level, atX - 1, atX, FLOOR - down, FLOOR - down + 2, site.z - 1, site.z, Blocks.AIR);
        PodEntity below = site.pod(atX, FLOOR - down);
        site.board(helper, below);
        return below;
    }

    /**
     * A crew {@code down} rows down and 9 aside, so its roof is over the lava {@code row} rows under the upper pod:
     * the lava is level with the crew's tunnel.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theLinerKeepsAShaftOpenLevelWithTheCrewsTunnel(GameTestHelper helper) {
        Plot plot = Plot.of(22);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    crewAside(helper, site, x - 10, 5);
                    site.open(x - 2, x - 1, FLOOR - 5, FLOOR - 1);
                    site.lava(x - 1, FLOOR - 3);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 1, FLOOR - 3)) {
                        throw failure(helper, "the liner closed the shaft level with the crew's tunnel");
                    }
                    return true;
                });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void coolantKeepsAShaftOpenLevelWithTheCrewsTunnel(GameTestHelper helper) {
        Plot plot = Plot.of(23);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        BlockPos floor = new BlockPos(x - 1, FLOOR - 1, plot.z() - 1);
        staged(
                helper,
                plot,
                site -> {
                    upper.add(cooled(helper, site));
                    crewAside(helper, site, x - 10, 2);
                    site.open(x - 2, x - 1, FLOOR - 2, FLOOR - 1);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (PodCoolant.quenches(upper.getFirst()) == PodCoolant.capacityAt(2)) {
                        return false;
                    }
                    var found = site.level.getBlockState(floor);
                    if (!found.isAir()) {
                        throw failure(helper, "level with the crew's tunnel the quenched lava left %s", found);
                    }
                    return true;
                });
    }

    /**
     * Each depth of a crew from 1 to 7 rows against each of the four floor rows the liner reaches: a cell no lower
     * than the crew's feet stays open, and answers with that row.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void everyFloorRowNoLowerThanTheCrewsFeetStaysOpen(GameTestHelper helper) {
        Plot plot = Plot.of(24);
        int x = plot.x();
        List<PodEntity> pods = new ArrayList<>();
        staged(
                helper,
                plot,
                site -> {
                    pods.add(cooled(helper, site));
                    RoomCarver.carve(site.level, x - 11, x - 10, FLOOR - 7, FLOOR + 1, site.z - 1, site.z, Blocks.AIR);
                    PodEntity below = site.pod(x - 10, FLOOR - 7);
                    site.board(helper, below);
                    pods.add(below);
                    site.open(x - 2, x - 1, FLOOR - 6, FLOOR - 1);
                },
                site -> {
                    List<String> wrong = new ArrayList<>();
                    for (int down = 1; down <= 7; down++) {
                        pods.get(1).setPos(x - 10, FLOOR - down, site.z);
                        for (int row = 1; row <= 4; row++) {
                            OptionalInt kept = CrewCellsProbe.keptFor(
                                    pods.getFirst(), new BlockPos(x - 1, FLOOR - row, site.z - 1));
                            OptionalInt expected = row <= down ? OptionalInt.of(FLOOR - down) : OptionalInt.empty();
                            if (!kept.equals(expected)) {
                                wrong.add("crew " + down + " down, row " + row + ": " + kept);
                            }
                        }
                    }
                    if (!wrong.isEmpty()) {
                        throw failure(helper, "floor cells answered wrongly: %s", wrong);
                    }
                    return true;
                });
    }

    /** A pod's own lamps stand in its bore as light blocks, which do not make the shaft under a cell any less dug. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aLampInTheShaftStillReadsAsDug(GameTestHelper helper) {
        Plot plot = Plot.of(25);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    crewAside(helper, site, x - 10, 9);
                    site.open(x - 2, x - 1, FLOOR - 3, FLOOR - 1);
                    site.level.setBlock(
                            new BlockPos(x - 1, FLOOR - 2, site.z - 1), Blocks.LIGHT.defaultBlockState(), 3);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 1, FLOOR - 1)) {
                        throw failure(helper, "the liner took a lamp in the shaft for a floor");
                    }
                    return true;
                });
    }

    /** A crew beside at the same level climbs past none of the floor, which is lower than its feet. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theFloorIsLinedOverACrewBesideAtTheSameLevel(GameTestHelper helper) {
        Plot plot = Plot.of(26);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    crewAside(helper, site, x - 10, 0);
                    site.open(x - 2, x - 1, FLOOR - 3, FLOOR - 1);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (!site.isBrick(x - 1, FLOOR - 1)) {
                        throw failure(helper, "a crew at the same level needs nothing of the floor left open");
                    }
                    return true;
                });
    }

    /** Past 30 s the liner says it again. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1000)
    public void theLinersLineComesBackAfterThirtySeconds(GameTestHelper helper) {
        Plot plot = Plot.of(27);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        int[] ticks = {0};
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    // Aside: the lava that runs down the shaft for those 30 s would burn a pod under it out.
                    crewAside(helper, site, x - 10, 9);
                    site.open(x - 2, x - 1, FLOOR - 3, FLOOR - 1);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    // The lava left in the floor would burn the upper pod out before the second ring.
                    upper.getFirst().setHull(upper.getFirst().maxHull());
                    if (++ticks[0] == 620) {
                        upper.getFirst()
                                .setAttached(
                                        PodLiner.STATE,
                                        Versioned.of(new PodLiner.State(
                                                Optional.of(new PodLiner.Anchor(FLOOR + 4, x - 1, site.z - 1)))));
                    }
                    if (ticks[0] < 640) {
                        return false;
                    }
                    if (toldTimes(site, LINE) != 2) {
                        throw failure(helper, "a ring past 30 s should tell again: told %s times", toldTimes(site));
                    }
                    return true;
                });
    }

    /** And so does the coolant. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1000)
    public void theCoolantsLineComesBackAfterThirtySeconds(GameTestHelper helper) {
        Plot plot = Plot.of(28);
        int x = plot.x();
        int[] ticks = {0};
        staged(
                helper,
                plot,
                site -> {
                    cooled(helper, site);
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (++ticks[0] == 620) {
                        site.lava(x - 1, FLOOR - 1);
                    }
                    if (ticks[0] < 660) {
                        return false;
                    }
                    if (toldTimes(site, BOILED) != 2) {
                        throw failure(helper, "a quench past 30 s should tell again: told %s times", toldTimes(site));
                    }
                    return true;
                });
    }

    /** Two crews keep one cell open: the line names the nearer one. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theNearestOfTwoCrewsIsNamed(GameTestHelper helper) {
        Plot plot = Plot.of(29);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    crewAside(helper, site, x - 10, 6);
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    List<TranslatableContents> lines = told(site.players.getFirst());
                    if (lines.size() != 1
                            || !Integer.valueOf(6).equals(lines.getFirst().getArgs()[0])) {
                        throw failure(helper, "the crew 6 m down is the nearer of the two: told %s", lines);
                    }
                    return true;
                });
    }

    /** The wreck is within 32 blocks and its crewed tug is not. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aWreckWithinReachCountsThoughItsTugStandsOutside(GameTestHelper helper) {
        Plot plot = Plot.of(30);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    site.open(x - 2, x - 1, FLOOR - 3, FLOOR - 1);
                    RoomCarver.carve(site.level, x - 38, x - 31, FLOOR - 9, FLOOR - 7, site.z - 1, site.z, Blocks.AIR);
                    PodEntity tug = TestEntities.create(PodRegistry.TUG, site.level);
                    tug.setPos(x - 36.5, FLOOR - 9, site.z - 0.5);
                    site.level.addFreshEntity(tug);
                    site.pods.add(tug);
                    site.board(helper, tug);
                    PodTowing.attach(tug, site.pod(x - 31, FLOOR - 9));
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (site.isBrick(x - 1, FLOOR - 1)) {
                        throw failure(helper, "the liner missed a wreck whose tug stands just outside 32 blocks");
                    }
                    return true;
                });
    }

    /** A crew level with the pod is beside it, not some metres below (#2785): the boiled line. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aCrewAtTheSameLevelReadsAsBesideWhenTheCoolantBoilsItsLava(GameTestHelper helper) {
        besideLine(helper, Plot.of(31), 0, site -> cooled(helper, site), BESIDE_BOILED);
    }

    /** A crew a row over the pod's feet is beside it too, not a number of metres below. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aCrewARowOverThePodsFeetReadsAsBeside(GameTestHelper helper) {
        besideLine(helper, Plot.of(35), 1, site -> cooled(helper, site), BESIDE_BOILED);
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aCrewTwoRowsOverThePodsFeetReadsAsBeside(GameTestHelper helper) {
        besideLine(helper, Plot.of(36), 2, site -> cooled(helper, site), BESIDE_BOILED);
    }

    /** The same for the lava the liner leaves open. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aCrewAtTheSameLevelReadsAsBesideWhenTheLinerLeavesItsLava(GameTestHelper helper) {
        Plot plot = Plot.of(37);
        int x = plot.x();
        staged(
                helper,
                plot,
                site -> {
                    // Only a Hauler stands taller than a crew level with it, so only its ring has a cell over the crew.
                    site.open(x - 2, x + 1, FLOOR, FLOOR + 6);
                    RoomCarver.carve(site.level, x - 2, x + 1, FLOOR, FLOOR + 3, site.z - 2, site.z + 1, Blocks.AIR);
                    PodEntity pod = site.pod(PodRegistry.HAULER, x, FLOOR, site.z);
                    fitLiner(helper, site.board(helper, pod), pod);
                    ringDue(pod);
                    crewAside(helper, site, x - 3, 0);
                    site.lava(x - 3, FLOOR + 3);
                },
                site -> besideRead(helper, site, BESIDE));
    }

    /** A crew {@code up} rows over the upper pod's feet, two columns west. */
    private static void besideLine(GameTestHelper helper, Plot plot, int up, Stage pod, String key) {
        int x = plot.x();
        staged(
                helper,
                plot,
                site -> {
                    pod.set(site);
                    // Two columns west: clear of the upper pod's hull, within the nozzles' reach of one.
                    crewAside(helper, site, x - 2, -up);
                    site.lava(x - 2, FLOOR + up);
                    site.lava(x, FLOOR - 1);
                },
                site -> besideRead(helper, site, key));
    }

    private static boolean besideRead(GameTestHelper helper, Site site, String key) {
        List<TranslatableContents> lines = told(site.players.getFirst());
        if (lines.isEmpty()) {
            return false;
        }
        if (!lines.getFirst().getKey().equals(key) || lines.getFirst().getArgs().length != 0) {
            throw failure(helper, "a crew at the same level should read %s: told %s", key, lines);
        }
        return true;
    }

    /** The floor clause is for the floor: over the upper pod's own roof a crew aside keeps nothing open (#2754). */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aCrewAsideKeepsNothingOpenOverTheUpperPodsRoof(GameTestHelper helper) {
        Plot plot = Plot.of(32);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        BlockPos roof = new BlockPos(x - 1, FLOOR + 3, plot.z() - 1);
        staged(
                helper,
                plot,
                site -> {
                    upper.add(cooled(helper, site));
                    crewAside(helper, site, x - 10, 9);
                    site.lava(x - 1, FLOOR + 3);
                    // In rock under the pod's other column, to set the nozzles off.
                    site.lava(x, FLOOR - 1);
                },
                site -> {
                    if (PodCoolant.quenches(upper.getFirst()) == PodCoolant.capacityAt(2)) {
                        return false;
                    }
                    var found = site.level.getBlockState(roof);
                    if (!found.is(PodCoolant.rockAt(upper.getFirst()))) {
                        throw failure(helper, "the roof is no floor: the quenched lava left %s", found);
                    }
                    return true;
                });
    }

    /**
     * A shaft beside the upper pod that leads off sideways is not covered (ADR 0321): its cells are over no crew and
     * in no floor, so the ring is laid.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theRingBesideTheFloorIsLaidOverACrewThatIsAside(GameTestHelper helper) {
        Plot plot = Plot.of(33);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    crewAside(helper, site, x - 10, 9);
                    site.open(x - 2, x - 1, FLOOR - 3, FLOOR - 1);
                    site.lava(x - 2, FLOOR - 1);
                },
                site -> {
                    if (!rungAt(upper.getFirst(), FLOOR)) {
                        return false;
                    }
                    if (!site.isBrick(x - 2, FLOOR - 1)) {
                        throw failure(helper, "the floor clause reached a cell of the ring");
                    }
                    return true;
                });
    }

    /** While something holds the pilot, the line goes to chat and leaves the action bar to the way out. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void aHeldPilotReadsTheLineInChat(GameTestHelper helper) {
        Plot plot = Plot.of(34);
        int x = plot.x();
        List<PodEntity> upper = new ArrayList<>();
        int[] ticks = {0};
        staged(
                helper,
                plot,
                site -> {
                    upper.add(liner(helper, site));
                    // The Undertow's coil stays on a seated pilot; a limpet lets go at their next suit second.
                    upper.getFirst()
                            .setAttached(
                                    UndertowSigns.SIGNS,
                                    Versioned.of(new UndertowSigns.Signs(UndertowSigns.Does.COILS, Vec3.ZERO, 1, 0)));
                    crewBelow(helper, site, x - 1, 12);
                    site.lava(x - 1, FLOOR - 1);
                },
                site -> {
                    // The chat is read on the mock's tick, so it lags the send.
                    if (!rungAt(upper.getFirst(), FLOOR) || ++ticks[0] < 5) {
                        return false;
                    }
                    MockPlayer pilot = site.players.getFirst();
                    if (!PlayerHolds.any(pilot.player())) {
                        throw failure(helper, "the hold on the pilot ended before the line was read");
                    }
                    long chat = pilot.chatMessages().stream()
                            .map(Component::getContents)
                            .filter(line -> line instanceof TranslatableContents said
                                    && said.getKey().equals(LINE))
                            .count();
                    if (chat != 1 || toldTimes(site) != 0) {
                        throw failure(
                                helper,
                                "a held pilot reads it in chat: %s in chat, %s on the action bar",
                                chat,
                                toldTimes(site));
                    }
                    return true;
                });
    }

    /** The fitter's watch works by itself too (#713): lava in the floor over a crew stays. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theFittersWatchLeavesTheFloorOverACrewOpen(GameTestHelper helper) {
        watch(helper, Plot.of(38), 1, FLOOR - 1);
    }

    /** The same beside the hull, in the row of the pod's feet, over a shaft that lies past the pod's side. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + TICKS)
    public void theFittersWatchLeavesARowBesideThePodOverACrewOpen(GameTestHelper helper) {
        watch(helper, Plot.of(39), 3, FLOOR);
    }

    /**
     * Lava {@code west} columns west of the pod, over a crew's shaft, stays under a fitter's watch while the crew is
     * aboard, and is covered once they are not. Of the four above, the pilot and the fitter are told once.
     */
    private static void watch(GameTestHelper helper, Plot plot, int west, int lavaY) {
        int x = plot.x();
        int lavaX = x - west;
        int down = 12;
        int[] ticks = {0};
        staged(
                helper,
                plot,
                site -> {
                    RoomCarver.carve(site.level, x - 2, x + 1, FLOOR, FLOOR + 3, site.z - 2, site.z + 1, Blocks.AIR);
                    PodEntity pod = site.pod(OddPods.CREWED_TYPE, x, FLOOR, site.z);
                    for (int seat = 0; seat < 4; seat++) {
                        site.board(helper, pod);
                    }
                    crewBelow(helper, site, lavaX, down);
                    site.lava(lavaX, lavaY);
                    ServerPlayer fitter = site.players.get(3).player();
                    fitter.getInventory().add(new ItemStack(SlagBrick.item(), 64));
                    PodLining.toggle(fitter);
                },
                site -> {
                    boolean lava = site.level
                            .getFluidState(new BlockPos(lavaX, lavaY, site.z - 1))
                            .is(FluidTags.LAVA);
                    if (++ticks[0] < 60) {
                        return false;
                    }
                    if (ticks[0] > 60) {
                        return !lava;
                    }
                    for (int seat = 0; seat < 4; seat++) {
                        List<String> told = told(site.players.get(seat)).stream()
                                .map(line -> line.getKey() + " " + List.of(line.getArgs()))
                                .toList();
                        List<String> due = seat == 0 || seat == 3 ? List.of(LINE + " [" + down + "]") : List.of();
                        if (!lava || !told.equals(due)) {
                            throw failure(
                                    helper, "over a crew: lava still there: %s, seat %s was told %s", lava, seat, told);
                        }
                    }
                    site.players.get(4).player().stopRiding();
                    return false;
                });
    }
}
